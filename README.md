# Πανηγύρια

Full-stack εφαρμογή διαχείρισης πανηγυριών και εκδηλώσεων (PHP REST/web backend + Kotlin / Jetpack Compose Android client). Περιλαμβάνει αποθήκευση SHA-256 tokens, έλεγχο πρόσβασης βάσει ρόλου, ιδιωτικές εκδηλώσεις/σημειώσεις, εξαγωγή στοιχείων από αφίσες μέσω Gemini API, αυτόματη δημιουργία ημερήσιων εκδηλώσεων από εύρος ημερομηνιών και web viewer με σύνδεση μέσω fragment (#token=) ή query param.


```
panigiria-mobile-app/
├── server/   → ανεβαίνει στο https://www.example.com/panigiria-app/
└── android/  → η εφαρμογή Android (Kotlin + Jetpack Compose)
```

## 1. Server

1. Δημιούργησε token, από οποιονδήποτε φάκελο:

   **Mac** (από το Terminal):
   ```bash
   T=$(openssl rand -hex 32); echo "TOKEN: $T"; echo "SHA256: $(printf %s "$T" | shasum -a 256 | cut -d' ' -f1)"
   ```

   **Windows** (από το PowerShell, όχι από το cmd):
   ```powershell
   $b=New-Object byte[] 32; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); $T=[BitConverter]::ToString($b).Replace('-','').ToLower(); $h=[BitConverter]::ToString([Security.Cryptography.SHA256]::Create().ComputeHash([Text.Encoding]::UTF8.GetBytes($T))).Replace('-','').ToLower(); "TOKEN: $T"; "SHA256: $h"
   ```

   - Το **TOKEN** το κρατάς για την εφαρμογή και τον web viewer.
   - Το **SHA256** μπαίνει στο config.
2. Αντέγραψε το `server/inc/config.sample.php` σε `server/inc/config.php` και βάλε το SHA256 και το Gemini API key.
3. Ανέβασε **όλο το περιεχόμενο** του `server/` στον φάκελο `/panigiria-app/`, μαζί με τα κρυφά `.htaccess`.
4. Οι φάκελοι `data/`, `images/` και `logs/` πρέπει να είναι εγγράψιμοι από την PHP.
5. Έλεγχος: το `https://www.example.com/panigiria-app/data/`, το `.../logs/` και το `.../inc/config.php` πρέπει να δίνουν **403**.

### Logs σφαλμάτων
Τα σφάλματα 5xx του API και κάθε αποτυχημένη κλήση στο Gemini γράφονται στο `logs/errors-YYYY-MM.log`. Κρατιούνται οι τελευταίοι 6 μήνες (`log_months` στο config).

### Gemini API key (δωρεάν)
1. https://aistudio.google.com/apikey → σύνδεση με λογαριασμό Google.
2. **Create API key** (σε νέο project).
3. Αντέγραψέ το στο `gemini_api_key` του `config.php`.
4. **Μην** ενεργοποιήσεις billing. Έτσι δεν μπορεί να υπάρξει χρέωση. Αν ξεπεραστεί το όριο, η εφαρμογή ξαναδοκιμάζει αργότερα μόνη της.

### Web viewer: σύνδεση με link

Δύο τρόποι να συνδεθεί κάποιος:
1. Ανοίγει το `https://www.example.com/panigiria-app/` και γράφει το token στη φόρμα.
2. Ανοίγει ένα **link που περιέχει ήδη το token**, χωρίς να πληκτρολογήσει τίποτα:
   - **Προτεινόμενο:** `https://www.example.com/panigiria-app/#token=ΤΟ_TOKEN`
   - Εναλλακτικά: `https://www.example.com/panigiria-app/?token=ΤΟ_TOKEN`

Το token **μένει στη γραμμή διευθύνσεων**, ώστε το link να αντιγράφεται και να στέλνεται όπως είναι, σαν share. Ο browser το αποθηκεύει επίσης, οπότε την επόμενη φορά αρκεί και το σκέτο `https://www.example.com/panigiria-app/`, μέχρι να πατήσει «Αποσύνδεση». Η «Αποσύνδεση» σβήνει το token και από τη γραμμή διευθύνσεων.

Προτίμησε το `#token=`. Ό,τι υπάρχει μετά το `#` δεν στέλνεται ποτέ στον server, οπότε δεν γράφεται στα logs του hosting. Με το `?token=` το token καταγράφεται στα access logs του server.

Ένα link με token είναι **σαν κωδικός**. Όποιος το έχει βλέπει τα πανηγύρια. Για φίλους, στείλε link με token ρόλου `viewer`, ποτέ το δικό σου `admin`.

### Ρόλοι (`role` στο config)

| | `admin` | `viewer` |
|---|---|---|
| Βλέπει εκδηλώσεις και αφίσες (εφαρμογή και web) | ✓ | ✓ |
| Βλέπει ιδιωτικές εκδηλώσεις, ιδιωτικές εικόνες και ιδιωτικές σημειώσεις | ✓ | ✗ |
| Προσθέτει, επεξεργάζεται, διαγράφει | ✓ | ✗ |
| Κοινοποίηση αφίσας και AI ανάλυση | ✓ | ✗ |

Μια ολόκληρη εκδήλωση γίνεται ιδιωτική από την Επεξεργασία («Ιδιωτική εκδήλωση»). Το δημόσιο link της σταματά να λειτουργεί όσο είναι ιδιωτική.

Οι ιδιωτικές εκδηλώσεις, εικόνες και σημειώσεις **δεν στέλνονται ποτέ** από τον server σε token `viewer` ούτε στα δημόσια links εκδηλώσεων (`?e=`). Με token `admin` φαίνονται με ένδειξη «Ιδιωτική» στην εφαρμογή και στον web viewer. Στην εφαρμογή, με token `viewer` κρύβονται επίσης τα κουμπιά +, Επεξεργασία και Διαγραφή.

### Αφίσες με πολλές ημερομηνίες
Αν η αφίσα έχει πολλές ημερομηνίες ή εύρος (π.χ. 29/1 και 30/1, ή 25-28/7), αποθηκεύεται μία ξεχωριστή εκδήλωση για κάθε ημέρα (έως 31 ανά αφίσα). Όλες δείχνουν στο ίδιο αρχείο εικόνας, που σβήνεται μόνο όταν διαγραφεί η τελευταία από αυτές.

### Φίλοι
- **Μόνο προβολή των δικών σου:** πρόσθεσε στο `tokens` μια εγγραφή με `'role' => 'viewer'`.
- **Δικά τους πανηγύρια:** ανεβάζουν τον ίδιο φάκελο `server/` στον δικό τους server, με δικό τους token.

## 2. Εφαρμογή (Redmi / HyperOS)

**Στο κινητό, μία φορά:**
- Ρυθμίσεις → Σχετικά με το τηλέφωνο → πάτα 7 φορές το **OS version**.
- Ρυθμίσεις → Πρόσθετες ρυθμίσεις → Επιλογές προγραμματιστή:
  - **USB debugging**: ON
  - **Install via USB**: ON (θέλει λογαριασμό Xiaomi)

**Build και εγκατάσταση** με το κινητό συνδεδεμένο με USB:
`cd ~/Desktop/panigiria-mobile-app/android && ./gradlew installDebug`

**Μόνο το .apk** (για αποστολή σε φίλους):
`cd ~/Desktop/panigiria-mobile-app/android && ./gradlew assembleDebug`
→ `android/app/build/outputs/apk/debug/panigiria-mobile-app.<έκδοση>.apk` (π.χ. `panigiria-mobile-app.1.0.3.apk`)

**Μετά την εγκατάσταση:**
1. Προφίλ → διεύθυνση `https://www.example.com/panigiria-app/` + TOKEN → «Αποθήκευση & έλεγχος».
2. Ρυθμίσεις εφαρμογής → Αυτόματη εκκίνηση ON, Εξοικονόμηση μπαταρίας → Χωρίς περιορισμούς (για να ανεβαίνουν οι αφίσες στο παρασκήνιο).
