package gh.mutalib.sika.ui.settings

import gh.mutalib.sika.data.CategoryEntity
import gh.mutalib.sika.ui.count

// What the Settings screens show.

/**
 * One category as the Categories screen needs to see it: the row itself, and how many
 * transactions point at it.
 *
 * [uses] is what decides whether a put-away row can be *selected* for deleting. It is read from
 * the transactions table rather than stored on the category, because a stored count is a second
 * copy of a fact and second copies drift.
 *
 * ⚠ **It no longer decides which button a row shows.** Until 2026-09-03 an unused category got
 * a bin and a used one got the minus, which meant Mutalib's phone — where only Food had ever
 * been used — showed exactly one minus and six bins. Putting a category away is now offered on
 * every row regardless of use, because it is reversible and harmless; deleting moved to a
 * long-press on the put-away side, where the thing being deleted is already out of the way.
 */
data class CategoryRow(val category: CategoryEntity, val uses: Int) {
    val canDelete: Boolean get() = uses == 0 && !category.isProtected
    val canHide: Boolean get() = !category.isProtected
}

data class SettingsState(
    val loading: Boolean = true,
    val transactions: Int = 0,
    val gaps: Int = 0,

    val needsReview: Int = 0,
    val categories: List<CategoryRow> = emptyList(),
    val rulesCount: Int = 0,
    /** PLAN I1: the money-in labels, kept apart from [categories] (spending). */
    val moneyInCategories: List<CategoryRow> = emptyList(),
) {
    val inUse: List<CategoryRow> get() = categories.filter { !it.category.isHidden }
    val putAway: List<CategoryRow> get() = categories.filter { it.category.isHidden }
    /** True when every transaction on record balances. The one claim worth leading with. */
    val allBalancing: Boolean get() = gaps == 0
}

/** What just happened, shown once and then dismissed. Null means nothing to say. */
data class Toast(val text: String, val bad: Boolean = false)
