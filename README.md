# Dastavez

A personal Android app to store, organize and find important documents.

## What works in 0.1

- Add PDFs and images, or share them to Dastavez from another app
- Read text on the phone (Latin script only), then suggest a title, category and expiry date
- Suggest a new category when none fits. Nothing is created until you confirm
- Offline search with synonyms, and an optional "Ask AI" search
- Fingerprint, face or screen lock, and shortcuts to DigiLocker and mParivahan
- Favourites, sharing and duplicate detection

## Not built yet

- **Backup.** Uninstalling the app deletes its copies, so keep your original files
- Automatic detection of new files on the phone
- Expiry notifications and a home screen widget

## Run it

1. Open this folder in Android Studio and let it sync.
2. Turn on USB debugging on your phone and connect it.
3. Press Run.

Core tests: `./gradlew :core:test`

GitHub Actions also builds a test APK on every push. Each run signs it with a different key, so Android
will not install one over another. Don't keep real documents in those builds.

## Design

| Pattern | Where | Why |
|---|---|---|
| Strategy | `AiProvider`, `DocumentClassifier`, `DocumentSearch` | Swap the implementation without touching callers |
| Factory + Registry | `AiProviderFactory`, `AiProviderRegistry` | One place that lists the providers |
| Adapter | `GeminiProvider`, `OpenAiCompatibleProvider` | Hide each vendor's API format |
| Decorator | `RedactingAiProvider` | Masks ID numbers for every provider |
| Chain of Responsibility | `ClassifierChain` | Free offline rules first, then AI |
| Repository | `DocumentRepository` | One entry point to files and the database |

`core` is plain Kotlin with no Android code. `app` holds the Android parts.

### Add an AI provider

1. Create a class in `core/.../ai` that implements `AiProvider`.
2. Create its `AiProviderFactory` with an id, a name and defaults.
3. Add the factory to the list in `AiProviderRegistry`.

It then appears in Settings. For services with an OpenAI-style API, no code is needed: choose
"OpenAI-compatible" and enter the address and model.

## Privacy

- AI is off by default. The API key is entered in Settings and encrypted with Android Keystore.
  Never put a key in the code.
- Documents the rules recognize are never sent to AI, nor is text with common ID wording, or an Aadhaar or PAN number.
- For other documents, known ID formats, phone numbers, emails and labelled birth dates are masked.
  Names and addresses are not.
- "Ask AI" sends the question plus document titles, categories and types, but no document text.
- These checks depend on the text being read correctly, so a blurry ID could be missed.
- Files sit in the app's private storage, protected by the phone's own encryption.
