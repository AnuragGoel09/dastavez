# Tuck

Called Dastavez until 0.4.5. The code, package and key keep that name, so updates install over the old app and old backups still open.

A personal Android app to store, organize and find important documents.

## Get it

Every version that passes its tests is on this repo's Releases page as `Tuck-x.y.z.apk`, for Android 9 and newer.
Raise `versionCode` and `versionName` in `app/build.gradle.kts` for each new one, or nothing new is published.

Before publishing, GitHub opens the app's main screens on a virtual phone (`EveryScreenTest`) and starts the real APK there
(`.github/scripts/try-release.sh`). The scan, text reading and the on-phone model still need a try on a real phone.

## What it does (0.9.4)

- Ask Tuck: ask about your papers in your own words. The AI service searches and reads them in steps, each step is shown,
  and the papers behind the answer can be opened. It can only read (`PaperAgent`)
- In a scan, the AI service also suggests a title, and for an unknown paper a kind and category. A new category is only added when
  you save the paper

- Your own AI service can recognize papers in a scan instead of the model on the phone. Five papers share one request, two requests
  run side by side, and after an error or a used-up limit Tuck carries on with its rules and asks again later

- Smarter recognition is offered during the first steps and once on Home. It downloads on Wi-Fi in the background, and
  papers that are still waiting are then sorted again. Phones with little memory are not offered it

- Without a PUC certificate, a vehicle check shows the PUC date that is printed on its RC

- Search in the files a scan found: by name, category, folder or words inside. Filters: has my name, category, paper, file type, date, folder. The main search has filters too
- Quick clean-up: files that look alike are answered together. Papers with the user's name are never offered for it
- First steps for a new user: name, vehicles, find papers. A welcome-back screen behind the fingerprint prompt
- Vehicles tab: every bike and car with its details, expiry dates and papers. Add, edit or remove them there
- Vehicle cards side by side on Home, opening on the one used last. Every category shows how many papers it holds
- A vehicle's name, such as "Classic 350", links papers without a number. Such a paper is saved alone only when your
  own name is on it too, and the on-phone model can veto the match
- Undo after deleting or "Not mine", a calendar for expiry dates, and Settings in six short pages

- Crash protection: a file or model that closes the app is left alone next time, and repeated crashes pause automatic
  scans. Settings > Problem report shows why the app closed, and a rescue screen
  shows it when the app cannot start

- Notifications with an icon and colour per kind: expiry reminders, papers saved for you (with Undo), papers that
  need an answer, and live scan progress with Stop. A locked phone shows no details

- Optional on-phone model (EmbeddingGemma 2, 165 MB) that gives a second opinion on what each paper is.
  When it disagrees with the rules, the app asks instead of guessing
- Saves without asking based on confidence (Careful, Balanced, Relaxed) and ownership. Both are required
- Copies of one paper are stacked under one entry. Older versions, such as last year's insurance, are kept apart
- Open any file before deciding about it
- Light, dark or phone theme

- Bike and car checks: DL, RC, insurance and PUC, matched by registration number only
- Packs for job applications, admission and renting, with missing papers shown and one-tap sharing
- Saves papers that carry your name or vehicle number without asking, with undo. Asks about the rest
- Key documents first in every category, old papers below

- Scans the phone for PDF, Word and Excel files (photos optional) and suggests where each belongs
- Watches for new downloads and transfers, and notifies you when one looks like a document
- Fixed offline rules for Bike, Car, House, Education, Identity, Work, Finance, Bills, Health and Travel
- Links papers of the same vehicle by registration or chassis number
- Offline search with synonyms, and optional AI suggestions
- Edit details, star, share, zoom, expiry reminders, screen lock
- Encrypted backup and restore

A scan only reads files. It never moves, changes or deletes them, and uses an AI service only when you set one up.
Text is read from Latin script only: 5 pages when you add a file, 3 pages in a scan.

## Not built yet

- Home screen widget, offline search by meaning, AI organizer, Hindi text reading, iPhone version

## Run it

1. Open this folder in Android Studio and let it sync.
2. Turn on USB debugging on your phone and connect it.
3. Press Run.

Core tests: `./gradlew :core:test`

### Permanent signing key for GitHub builds

GitHub does not build without it, because Android would refuse to update an app signed with another key.
Losing the key means that nobody can update any more.
Create the key once, keep a safe copy, and never commit it:

    keytool -genkeypair -keystore ~/dastavez.jks -alias dastavez -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Dastavez"
    base64 -i ~/dastavez.jks | pbcopy

In the repo's Settings > Secrets and variables > Actions, add `KEYSTORE_BASE64` (paste) and `KEYSTORE_PASSWORD`.

## Design

| Pattern | Where | Why |
|---|---|---|
| Strategy | `AiProvider`, `DocumentClassifier`, `DocumentSearch` | Swap the implementation without touching callers |
| Factory + Registry | `AiProviderFactory`, `AiProviderRegistry` | One place that lists the providers |
| Adapter | `GeminiProvider`, `OpenAiCompatibleProvider` | Hide each vendor's API format |
| Decorator | `RedactingAiProvider` | Masks ID numbers for every provider |
| Chain of Responsibility | `ClassifierChain` | Free offline rules first, then AI |
| Adapter | `GemmaEngine` | Calls a library built with newer tools by name, so the compiler never sees it |
| Specification | `Packs`, `OwnerMatcher` | Rules for what belongs where, as plain testable data |
| Repository | `DocumentRepository` | One entry point to files and the database |

`core` is plain Kotlin with no Android code. `app` holds the Android parts.

### Add an AI provider

1. Create a class in `core/.../ai` that implements `AiProvider`.
2. Create its `AiProviderFactory` with an id, a name and defaults.
3. Add the factory to the list in `AiProviderRegistry`.

It then appears in Settings. For services with an OpenAI-style API, no code is needed: choose
"OpenAI-compatible" and enter the address and model.

`AiSorter` turns any provider into the second opinion for scans. `PAPERS_PER_REQUEST` and `REQUESTS_AT_ONCE` are at its end.
`Recognition` is the one place that chooses between the AI service, the model on the phone and the rules alone.

### How Ask Tuck works

`PaperAgent` asks the model in a loop. Each reply is either a tool call, `SEARCH: words` or `READ: number`, which runs on the phone, or
the final `ANSWER`. The calls are plain text, not a vendor's function calling format, so they work with every provider and model.
To add a tool, add its marker, its code and one line in the instructions.

### Cloudflare Workers AI

In Settings > Advanced > AI, choose "Cloudflare Workers AI" and enter the API token, the account ID and a model.
The default model works on the free plan. Another model is only another name in the Model field.

## Licences

The model is licensed under Apache 2.0. The Inter typeface is bundled under the SIL Open Font License. See `licenses/Inter.txt`.

## Privacy

- Google's ML Kit reads text on the phone and does not send it anywhere, but it does send Google technical data about its own use.
  The app says so under Settings > About and privacy, which Google's terms ask for.
- The on-phone model is downloaded once from Hugging Face, pinned to one revision and checked by SHA-256.
  After that it works offline, and document text never leaves the phone for it.
- Your name and vehicle numbers from Settings are stored only on the phone.
- Without an AI service, a scan sends nothing. With one, and "Sort scanned papers with it" on, a scan sends the file name and the first
  1,500 characters of each paper. The file itself is never sent. Papers that the rules know as ID cards are left out.
  The user's own name and known ID formats are hidden first. Other people's names and addresses are not.
- AI is off by default. Once on, still unrecognized documents you add yourself are sent for a suggestion. The API key is entered in Settings and encrypted with Android Keystore.
  Never put a key in the code.
- For that suggestion, text with common ID wording, or an Aadhaar or PAN number, is not sent.
- For other documents, known ID formats, phone numbers, emails and labelled birth dates are masked.
  Names and addresses are not.
- A scan with an AI service also sends the names of your categories.
- "Ask Tuck" sends the question, the last two questions with their answers, a list of papers (title, category, kind, expiry date, vehicle
  name) and up to 3,000 characters of each paper it opens. ID card text is not sent, and the same details are hidden as in a scan.
- These checks depend on the text being read correctly, so a blurry ID could be missed.
- Backups are encrypted with AES-256-GCM, using a key made from your password.
- Files sit in the app's private storage, protected by the phone's own encryption.
