<img src="docs/logo.svg" width="96" alt="The Finotra logo: a wallet with a small bar chart on it">

# Finotra

**Finotra reads your mobile money and bank SMS and shows you how you spent your money.**

Every time you pay someone with mobile money, or your bank takes something out, you get an SMS. After a few
weeks there are hundreds of them, and nobody is going to sit down and add them up. Finotra does that part. The app
goes through the money SMS on your Android phone and puts them in one clear record: how much you received, how much
you spent and on what, and your balance.

I made it because I was spending a lot and couldn't say on what.

### [Download Finotra for Android](https://github.com/Mutalib713/finotra/releases/latest/download/Finotra.apk)

It's free. There's no account to make, and it has no internet permission, so your records stay on your phone unless
you share them yourself.

<img src="docs/screenshots/home.png" width="250" alt="Home: total spent this month, the balance, and a card for each account"> <img src="docs/screenshots/report.png" width="250" alt="The report for one month, week by week"> <img src="docs/screenshots/spending.png" width="250" alt="A ring chart of what the money was spent on">

*The names and amounts in these pictures are made up.*

## How it works

When you open Finotra for the first time, it looks through your SMS and shows you which wallets and banks it
found. You tick the ones you want. Your history fills in straight away, because those SMS were already on your phone.

After that you mostly leave it alone. When a payment SMS arrives, Finotra writes it down. If it doesn't know
what the payment was for, it asks you there and then, while you still remember:

<img src="docs/screenshots/ask.png" width="380" alt="A notification: GHS 9.00 to CORNER CAFE. What was it for? Food, Transport, Data"> <img src="docs/screenshots/always.png" width="380" alt="The next question: just this one, or always CORNER CAFE?">

Say **Always** and it won't ask about that shop again.

## What it reads

Finotra knows how these four write their SMS:

- MTN MoMo
- Telecel Cash
- GCB Bank
- CalBank

If you use something else, like AT Money or another bank, tick it anyway. Finotra will work out the amount, the
name and the balance by itself, and mark what it isn't sure about. If it gets one wrong, you correct it once and
it learns how that sender writes.

If you have two SIMs on the same network, or two accounts at the same bank, it can keep them apart. When it isn't sure,
it asks you first.

## What you can do with it

- **See your month.** What you received, what you spent and your balance, for one account or all of them together.
- **Find any payment.** Search by name, amount or ID, or filter by date and category.
- **Catch missing money.** Most SMS say what your balance is, so Finotra can check the sums. If your balance drops and
  no SMS explains it, the app tells you.
- **Set limits.** Pick an amount for food, transport or anything else, and get a warning at 80% and again at 100%.
- **Save towards something**, and keep track of who owes you and who you owe.
- **Add cash.** No SMS arrives when you pay with notes and coins, so you can type those in.
- **Split a payment.** One trip to the shop can be part food and part airtime.
- **Get a report** for a week, a month, a year or any dates you like, and share it as a PDF or a spreadsheet.
  If you're a student, you can get one for the whole semester.
- **Put it on your home screen.** There are four small cards to choose from. One lets you say what a payment was for
  without opening the app.

Moving money between your own accounts isn't counted as spending.

## Installing it

You need an Android phone with **Android 12 or newer**. It can't work on an iPhone, because Apple doesn't let apps
read SMS.

Finotra isn't on the Play Store, so it takes a few more taps than usual:

1. Open this page **on your phone** and tap the download link above.
2. Open the file. Android will ask if your browser is allowed to install apps. Say yes. You can turn that off again
   afterwards.
3. Google Play Protect may warn you. That's fair: the app reads SMS and comes from outside the Play Store, and
   some scam apps do exactly that. Only carry on if you trust where you got it. The code is all here if you want to
   check it first.
4. Open Finotra and follow the steps.

**Is the SMS switch greyed out?** Open your phone's Settings → Apps → Finotra, tap the three dots at the top right
and choose **Allow restricted settings**. Then try again.

**Did Play Protect block it completely?** Then it can't go on that phone for now. Please don't switch Play Protect
off for it.

## Your SMS and your privacy

You'd be letting an app read your SMS, so here is exactly what that means.

**Android gives an app all your SMS or none of them.** There's no "money SMS only" setting. Finotra records SMS only
from the senders you ticked. The only time it looks at everything is when it searches for your accounts. It does that
on your phone, and keeps the sender names and how many SMS there were, not the messages themselves. This is a promise
I'm making, not something Android checks.

**It can't go online.** This one Android does check. An app has to ask for internet access, and
Finotra never asks, so Android won't let it connect. You can see for yourself in
[the file that lists its permissions](app/src/main/AndroidManifest.xml). There are four: read SMS, receive new SMS,
show notifications, and start its reminders again after the phone restarts.

**Nobody has a copy but you.** That also means nobody can give it back. If you lose the phone, your payments can be
rebuilt from the SMS you still have, but your categories, notes, goals, cash and debts can't. Go to
Settings → **Export everything** now and then, and keep the file somewhere safe. It holds your full money history, so
be careful who you send it to.

## What it can't do

- It can't see cash. When you withdraw, it asks what the money was for.
- It can't know about a payment if no SMS came. It can notice that money is missing, but not how it was spent.
- It can misread a sender it hasn't met before. Check the first few.
- It believes the name on an SMS. If someone sends a convincing fake, it could be written down as real. Your next
  real balance won't match, and Finotra will point that out, but it can't stop the fake from arriving.
- It doesn't sync between phones.

It's still young, too. Earlier versions have been in daily use on one phone, a Pixel 6 Pro, and it hasn't
been tried on many others. Compare its totals with your real balance before you rely on them.

## Questions and problems

[Open an issue](https://github.com/Mutalib713/finotra/issues) and tell me what happened. Issues are public, so
**please don't paste a real money SMS, a phone number or a picture of your balance.** Change the names and numbers
first, but keep the wording the same. The wording is the part that helps.

## For developers

Finotra is written in Kotlin with Jetpack Compose, and keeps its records in a Room (SQLite) database on the phone.
There is no server.

```bash
git clone https://github.com/Mutalib713/finotra.git
cd finotra
./gradlew assembleDebug      # build the app
./gradlew installDebug       # build it and put it on a connected phone
./gradlew check              # lint and the unit tests
```

You need JDK 17 or newer and the Android SDK. Opening the folder in Android Studio sorts out both. From the command line,
tell Gradle where the SDK is in a file called `local.properties`: `sdk.dir=/path/to/Android/Sdk`. On Windows, use
forward slashes there.

`./gradlew connectedDebugAndroidTest` tests the database on a real device or an emulator. **It uninstalls Finotra when it
finishes, and the records go with it**, so never run it on a phone you use.

| Folder | What's in it |
|---|---|
| `parser/` | Turns one SMS into one transaction. Plain Kotlin, no Android. |
| `sms/` | How SMS get in: as they arrive, and by checking the inbox when the app opens. |
| `accounts/` | Finding your accounts, and learning how a new sender writes. |
| `ledger/` | The sums: balance checks, categories, limits, reports. |
| `data/` | The database, its upgrades, and backup and restore. |
| `notify/`, `widget/` | Notifications and home-screen cards. |
| `ui/` | The screens. |

They're all under `app/src/main/java/gh/mutalib/sika/`. The app was called Sika until December 2026, and the code still
uses that name, because changing an app's ID would make Android treat it as a different app. Some comments
mention `PROFILE.md`, `PLAN.md` or the "Sacred Rules". Those are my own working notes and aren't published.

The build tools only work together at these versions: AGP 8.13.2, Kotlin 2.3.21, KSP 2.3.11, Gradle 9.4.1.

## Credits

The typeface is [IBM Plex Sans](licenses/IBM-Plex-Sans-OFL.txt) and the icons are from
[Lucide](licenses/Lucide-ISC.txt). I haven't chosen a licence for Finotra's own code yet, so you're welcome to read it,
but please ask before you reuse it.

Finotra isn't made by, or connected to, MTN, Telecel, AT, GCB Bank or CalBank.
