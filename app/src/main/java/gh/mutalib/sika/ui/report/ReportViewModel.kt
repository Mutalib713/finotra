package gh.mutalib.sika.ui.report

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import gh.mutalib.sika.data.DemoMode
import gh.mutalib.sika.data.SikaDatabase
import gh.mutalib.sika.data.TermEntity
import gh.mutalib.sika.data.Terms
import gh.mutalib.sika.ledger.Accounts
import gh.mutalib.sika.ledger.CashBook
import gh.mutalib.sika.ui.accounts.ChosenAccount
import gh.mutalib.sika.ledger.Period
import gh.mutalib.sika.ledger.PeriodMode
import gh.mutalib.sika.ui.cash.CashViewModel
import gh.mutalib.sika.ledger.PastReports
import gh.mutalib.sika.ledger.PeriodSummary
import gh.mutalib.sika.ledger.summarise
import gh.mutalib.sika.ledger.today
import gh.mutalib.sika.ui.home.ACCRA
import gh.mutalib.sika.ui.onboarding.OnboardingPrefs
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Screen 3's state — PLAN task 13, extended on 2026-08-31 with week / month / semester.
 *
 * All the arithmetic lives in [summarise], which is pure and JVM-tested. This class only
 * decides *which stretch of time*, and joins that to the ledger.
 */
class ReportViewModel(app: Application) : AndroidViewModel(app) {

    private val dao = SikaDatabase.get(app).transactions()

    /**
     * Where a semester starts. Null until it is known.
     *
     * ⚠ Defaults to the oldest transaction in the ledger rather than to a guessed academic
     * date. KNUST's real term dates are a fact only Mutalib has, and putting invented dates
     * on this screen would be exactly the thing the report exists not to do.
     */
    private val semesterStart = MutableStateFlow<LocalDate?>(null)

    /** The oldest transaction on record — where "All" begins. */
    private val oldest = MutableStateFlow<LocalDate?>(null)

    private val _mode = MutableStateFlow(PeriodMode.MONTH)
    val mode: StateFlow<PeriodMode> = _mode

    private val _period = MutableStateFlow(
        Period.current(PeriodMode.MONTH, today(ACCRA), null),
    )
    val period: StateFlow<Period> = _period

    /**
     * ⚠ **A term the user typed beats the guess from the ledger.**
     *
     * Until 2026-09-01 SEMESTER ran from the oldest transaction on record, which is only the
     * start of a term by coincidence — it is really the date this phone first got a MoMo text.
     * Onboarding now asks, so the answer is used when there is one and the old guess stays as
     * the fallback for "I don't know the dates yet".
     */
    private val storedTerm: LocalDate? =
        OnboardingPrefs.termStart(app).takeIf { OnboardingPrefs.isStudent(app) }

    /**
     * The term list, ordered by start date. Empty until the first semester is named.
     *
     * ⚠ Declared ABOVE init (review C4). It used to sit below, and worked only because the
     * first database call suspended before init's coroutine touched it.
     */
    private val terms = MutableStateFlow<List<TermEntity>>(emptyList())

    init {
        viewModelScope.launch {
            // ⚠ Carries the old single term into the list before anything reads it, so a phone
            // upgrading from v1.0.1 keeps the semester it already had instead of losing it to
            // an empty table.
            val termDao = SikaDatabase.get(app).terms()
            Terms.ensureSeeded(app, termDao)
            // ⚠ **Watched, not read once** (review S8). A semester added in Settings used to
            // reach the report only after the app restarted.
            termDao.observe().collect { list ->
                terms.value = list
                if (_mode.value == PeriodMode.SEMESTER && list.isNotEmpty()) {
                    val current = _period.value
                    val same = list.indexOfFirst { it.matches(current) }
                    _period.value = semesterPeriod(if (same >= 0) same else termIndexFor(today(ACCRA)))
                }
            }
        }
        viewModelScope.launch {
            // PLAN C1: "All time" starts at the oldest thing on record, typed cash included, or
            // cash typed for a day before the first MoMo message would fall outside every report.
            // Watched, not read once: the first scan, or a newly ticked bank, brings older days in
            // while this screen already exists.
            combine(dao.observeOldest(), SikaDatabase.get(app).cash().observeAll()) { text, cash ->
                listOfNotNull(text, cash.minOfOrNull { it.occurredAt }).minOrNull()
            }.filterNotNull()
                .map { Instant.ofEpochMilli(it).atZone(ACCRA).toLocalDate() }
                .distinctUntilChanged()
                .collect(::startFrom)
        }
    }

    /** The ledger now begins on [date]: "All", and a semester with no dates of its own, start there. */
    private fun startFrom(date: LocalDate) {
        semesterStart.value = storedTerm ?: date
        oldest.value = date
        val guessed = _mode.value == PeriodMode.SEMESTER && terms.value.isEmpty()
        if (_mode.value == PeriodMode.ALL || guessed) {
            _period.value = Period.current(_mode.value, today(ACCRA), semesterStart.value, date)
        }
    }

    /** PLAN S1: the extra items of split payments, by transaction id. */
    private val items = SikaDatabase.get(app).items().observeAll()
        .map { list -> list.groupBy { it.transactionId } }

    /**
     * Reads the whole ledger rather than one period, because the comparison against the
     * previous one needs both. At Mutalib's volume — a few hundred rows — that is nothing,
     * and it makes switching mode instant with no round trip.
     */
    /** PLAN C1: typed cash and the starting cash. Never mixed into demo mode. */
    private val cash = CashViewModel.observeBook(SikaDatabase.get(app))
        // PLAN D1: and who owes whom, riding with the cash because combine takes five flows.
        .combine(SikaDatabase.get(app).debts().observeAll()) { book, lines ->
            Books(book, gh.mutalib.sika.ledger.DebtBook(lines))
        }

    private data class Books(val cash: CashBook, val debts: gh.mutalib.sika.ledger.DebtBook)

    /**
     * PLAN W2-6: the report follows the account chosen on Home or Activity, and says which at the
     * top. Rides with the cash, because combine takes at most five flows.
     */
    private val booksAndChoice = cash.combine(ChosenAccount.follow(app)) { book, choice -> book to choice }

    val summary: StateFlow<PeriodSummary?> =
        combine(dao.observeAll(), _period, DemoMode.rows, items, booksAndChoice) { all, period, demo, split, (book, choice) ->
            // PLAN W2-6: the balance at the end follows the choice too (every account on All).
            val end = minOf(
                period.endExclusive.atStartOfDay(ACCRA).toInstant().toEpochMilli(),
                today(ACCRA).plusDays(1).atStartOfDay(ACCRA).toInstant().toEpochMilli(),
            )
            // PLAN S1: a split payment counts under each of its categories. Demo rows have none.
            if (demo != null) {
                summarise(Accounts.view(demo, CashBook.EMPTY, choice).rows, period, ACCRA)
                    .copy(left = Accounts.leftAt(demo, CashBook.EMPTY, choice, end))
            } else {
                val view = Accounts.view(all, book.cash, choice)
                summarise(view.rows, period, ACCRA, items = split, cash = view.cash, debts = book.debts)
                    .copy(left = Accounts.leftAt(all, book.cash, choice, end))
            }
        }
            // S11: summarising walks the whole ledger; keep it off the drawing thread.
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Every year, named semester and month with something in it — the past-reports list (R5).
     * Shared by Settings and the Report tab, which show the same screen. Null until worked out,
     * like [summary]: an empty list would say "nothing yet" about a full ledger.
     */
    val pastReports: StateFlow<PastReports?> =
        combine(dao.observeAll(), terms, DemoMode.rows, items, cash) { all, list, demo, split, book ->
            gh.mutalib.sika.ledger.pastReports(
                demo ?: all,
                list.map { Period.namedSemester(it.name, it.start, it.endExclusive) },
                ACCRA,
                items = if (demo != null) emptyMap() else split,
                cash = if (demo != null) CashBook.EMPTY else book.cash,
                debts = if (demo != null) gh.mutalib.sika.ledger.DebtBook.EMPTY else book.debts,
            )
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Opens one month, from the monthly summary notification.
     *
     * ⚠ **The month the notification was about, not this month** (2026-12-06). Tapping
     * "November: GHS 671.75 out" on 1 December used to open Home, and Report then showed an
     * empty December, so the summary you tapped was nowhere on screen.
     */
    fun showMonth(month: YearMonth) {
        _mode.value = PeriodMode.MONTH
        _period.value = Period.monthOf(month.atDay(1))
    }

    /**
     * A term is the one a period shows when its dates match. Names are not unique (two
     * "First semester" rows are allowed), so matching by name opened the wrong one.
     */
    private fun TermEntity.matches(period: Period): Boolean =
        start == period.start && endExclusive == period.endExclusive

    /**
     * The last custom range he picked, so leaving Custom for Month and coming back lands on his
     * days again instead of the default 30 (R1). Lives as long as the screen's ViewModel.
     */
    private var lastCustom: Period? = null

    /** Switching mode always lands on the *current* week/month/semester, never a stale offset. */
    fun setMode(mode: PeriodMode) {
        _mode.value = mode
        _period.value = when (mode) {
            PeriodMode.SEMESTER -> semesterPeriod(termIndexFor(today(ACCRA)))
            PeriodMode.CUSTOM -> lastCustom
                ?: Period.current(mode, today(ACCRA), semesterStart.value, oldest.value)
            else -> Period.current(mode, today(ACCRA), semesterStart.value, oldest.value)
        }
    }

    /** A custom range from the picker, both days included (R1). */
    fun setCustom(first: LocalDate, last: LocalDate) {
        val range = Period.custom(first, last)
        lastCustom = range
        _mode.value = PeriodMode.CUSTOM
        _period.value = range
    }

    /** Opens any period — a past report picked from the list (R5). */
    fun show(period: Period) {
        if (period.mode == PeriodMode.CUSTOM) lastCustom = period
        _mode.value = period.mode
        _period.value = period
    }

    /**
     * ⚠ **A semester steps to the NEXT NAMED TERM, not by its own length in days.**
     *
     * The old behaviour shifted by however many days the current stretch happened to be, which
     * was the only thing possible when a semester was one anonymous range. Now that Mutalib
     * names them, "previous semester" has an exact meaning and it is a row in a list — and the
     * two answers disagree badly, because semesters are not equal lengths and the vacation
     * between them belongs to neither.
     *
     * Falls back to the day-shift when no terms are recorded, so someone who has never opened
     * the semester screen still gets a working ‹ ›.
     */
    fun step(steps: Long) {
        val current = _period.value
        if (current.mode == PeriodMode.SEMESTER && terms.value.isNotEmpty()) {
            val index = terms.value.indexOfFirst { it.matches(current) }
                .takeIf { it >= 0 } ?: termIndexFor(today(ACCRA))
            val target = (index + steps).toInt()
            if (target in terms.value.indices) _period.value = semesterPeriod(target)
            return
        }
        val next = current.shift(steps)
        if (current.mode == PeriodMode.CUSTOM && !next.startsAfter(today(ACCRA))) lastCustom = next
        // Never walk into the future: there is nothing there, and an empty state the user
        // navigated into by accident reads as a bug.
        if (!next.startsAfter(today(ACCRA))) _period.value = next
    }

    private fun termIndexFor(day: LocalDate): Int {
        val list = terms.value
        if (list.isEmpty()) return -1
        val here = Terms.currentOrLast(list, day)
        return list.indexOf(here).coerceAtLeast(0)
    }

    /**
     * A period for the term at [index], or the old open-ended stretch when there is no list.
     *
     * ⚠ The fallback matters: naming semesters is optional, and someone who never does must
     * keep exactly the behaviour they had before this existed.
     */
    private fun semesterPeriod(index: Int): Period {
        val list = terms.value
        val term = list.getOrNull(index)
            ?: return Period.current(
                PeriodMode.SEMESTER, today(ACCRA), semesterStart.value, oldest.value,
            )
        return Period.namedSemester(term.name, term.start, term.endExclusive)
    }

    val canStepForward: StateFlow<Boolean> = combine(_period, terms) { period, list ->
        if (period.mode == PeriodMode.SEMESTER && list.isNotEmpty()) {
            val i = list.indexOfFirst { it.matches(period) }
            i >= 0 && i < list.lastIndex
        } else {
            !period.shift(1).startsAfter(today(ACCRA))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
}
