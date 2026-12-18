# Panigiria

Full-stack festival and event management app (PHP REST/web backend + Kotlin / Jetpack Compose Android client). Includes SHA-256 token storage, role-based access control, private events and notes, poster detail extraction via the Gemini API, automatic creation of daily events from date ranges, and a web viewer that supports login via a URL fragment (`#token=`) or query parameter.


```
panigiria-mobile-app/
├── server/   → deployed to https://www.example.com/panigiria-app/
└── android/  → Android app (Kotlin + Jetpack Compose)
```

## 1. Server

1. Generate a token from any directory:

   **Mac** (in Terminal):
   ```bash
   T=$(openssl rand -hex 32); echo "TOKEN: $T"; echo "SHA256: $(printf %s "$T" | shasum -a 256 | cut -d' ' -f1)"
   ```

   **Windows** (in PowerShell, not Command Prompt):
   ```powershell
   $b=New-Object byte[] 32; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); $T=[BitConverter]::ToString($b).Replace('-','').ToLower(); $h=[BitConverter]::ToString([Security.Cryptography.SHA256]::Create().ComputeHash([Text.Encoding]::UTF8.GetBytes($T))).Replace('-','').ToLower(); "TOKEN: $T"; "SHA256: $h"
   ```

   - Keep the **TOKEN** for the app and web viewer.
   - Add the **SHA256** value to the config.
2. Copy `server/inc/config.sample.php` to `server/inc/config.php` and add the SHA256 value and Gemini API key.
3. Upload **all contents** of `server/` to the `/panigiria-app/` directory, including the hidden `.htaccess` files.
4. The `data/`, `images/`, and `logs/` directories must be writable by PHP.
5. Verify that `https://www.example.com/panigiria-app/data/`, `.../logs/`, and `.../inc/config.php` return **403**.

### Error logs
API 5xx errors and every failed Gemini API call are written to `logs/errors-YYYY-MM.log`. The most recent 6 months are retained (`log_months` in the config).

### Gemini API key (free)
1. Go to https://aistudio.google.com/apikey and sign in with a Google account.
2. Select **Create API key** (in a new project).
3. Copy it into `gemini_api_key` in `config.php`.
4. **Do not** enable billing; this prevents charges. If the quota is exceeded, the app retries automatically later.

### Web viewer: login links

There are two ways to log in:
1. Open `https://www.example.com/panigiria-app/` and enter the token in the form.
2. Open a **link that already contains the token**, without entering anything:
   - **Recommended:** `https://www.example.com/panigiria-app/#token=YOUR_TOKEN`
   - Alternatively: `https://www.example.com/panigiria-app/?token=YOUR_TOKEN`

The token **remains in the address bar**, so the link can be copied and shared as is. The browser also saves it, so next time you can simply open `https://www.example.com/panigiria-app/` until you select **Log out**. Logging out also removes the token from the address bar.

Prefer `#token=`. Anything after `#` is never sent to the server, so it is not recorded in the hosting logs. With `?token=`, the token is recorded in the server access logs.

A link containing a token is **like a password**. Anyone who has it can view the events. For friends, send a link with a `viewer` role token, never your `admin` token.

### Roles (`role` in the config)

| | `admin` | `viewer` |
|---|---|---|
| View events and posters (app and web) | ✓ | ✓ |
| View private events, images, and notes | ✓ | ✗ |
| Add, edit, and delete | ✓ | ✗ |
| Share posters and use AI analysis | ✓ | ✗ |

An entire event can be made private from Edit (**Private event**). Its public link stops working while the event is private.

Private events, images, and notes are **never sent** by the server to a `viewer` token or through public event links (`?e=`). With an `admin` token, they are shown with a **Private** label in the app and web viewer. In the app, the +, Edit, and Delete buttons are also hidden for `viewer` tokens.

### Posters with multiple dates
If a poster has multiple dates or a date range (e.g. 29/1 and 30/1, or 25–28/7), a separate event is saved for each day (up to 31 per poster). They all reference the same image file, which is deleted only when the last of those events is deleted.

### Friends
- **View your events only:** add an entry with `'role' => 'viewer'` to `tokens`.
- **Their own events:** they can upload the same `server/` directory to their own server and use their own token.

## 2. App (Redmi / HyperOS)

**On the phone, once:**
- Settings → About phone → tap **OS version** 7 times.
- Settings → Additional settings → Developer options:
  - **USB debugging**: ON
  - **Install via USB**: ON (requires a Xiaomi account)

**Build and install** with the phone connected via USB:
`cd ~/Desktop/panigiria-mobile-app/android && ./gradlew installDebug`

**Build the .apk only** (to send to friends):
`cd ~/Desktop/panigiria-mobile-app/android && ./gradlew assembleDebug`
→ `android/app/build/outputs/apk/debug/panigiria-mobile-app.<version>.apk` (e.g. `panigiria-mobile-app.1.0.3.apk`)

**After installation:**
1. Profile → enter the address `https://www.example.com/panigiria-app/` and TOKEN → **Save & test**.
2. App settings → turn Auto-start ON; Battery saver → No restrictions (so posters can be uploaded in the background).
