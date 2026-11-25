# Ride Calc (screenshot version, v3)

You take a normal screenshot of an inDrive ride request. Ride Calc notices the new screenshot in your gallery, reads the fare and the two map distances with on-device OCR, and shows a banner:

    🟢 Rs 24.1 /km

Pull the notification down to see every fare on the screen (Accept plus the counter-offers), each with its Rs/km and a colour band, then fuel, net profit, Rs/hour and your target on the last line.

Colour bands (rate vs your target): green ≥100%, light green ≥90%, yellow ≥75%, orange ≥60%, red below.

It never touches the inDrive app: no accessibility service, no overlay, no screen capture. The only internet use is signing in and re-checking your account; ride data never leaves the phone.

## Get the APK (no Android Studio)

1. Create a new **private** GitHub repo.
2. Upload everything in this folder, including the hidden `.github` folder.
3. Open the repo's **Actions** tab. "Build APK" starts by itself, about 5 minutes.
4. Download the **ride-calc-apk** artifact, unzip, install `app-debug.apk`.
5. If the run fails, copy the red error text and send it to Claude. **This code has never been compiled**, so a first-build error is likely, not just possible.

## Login (owner setup)

Sign-in uses Firebase email/password through Firebase's web API (project `indrive-a1ba9`), no `google-services.json` needed.

1. Firebase console > Authentication > Sign-in method: enable **Email/Password**. Create one user per driver.
2. Firebase console > Firestore Database: create it, then publish rules that let a user read only their own driver document and nothing else (the rules from earlier in the chat).
3. For each approved driver, create a document `drivers/<their uid>` (any field; add boolean `active = false` to suspend without deleting).
4. The app lets a user in only if their Firebase account exists AND `drivers/<uid>` exists.

Behaviour: sign in once (needs internet). After that the app works fully offline. Each time the app is opened online (at most every 10 min) it re-checks. If the account was deleted/disabled, or `drivers/<uid>` was removed, the phone is signed out and the watcher stops. No internet never signs anyone out, but after 30 days with no online check the app asks the user to connect (`Auth.OFFLINE_GRACE_DAYS`, 0 = never).

Honest limits: this is a debug APK with no obfuscation, so a determined person can patch the login out. It stops casual sharing, not a motivated cracker. A removed driver who keeps the app offline can keep using it until the 30-day limit.

## Take / skip advice and shared place stats

Settings > Ride suggestion turns the advice and the sharing on or off (both on by default).

What it does: reads the pickup and drop-off addresses from the card, matches them to one of ~70 areas (Kathmandu valley plus a few outer towns), and adds a line to the expanded notification, for example `✅ TAKE · Kirtipur busy · ~1.3 km empty back`. It adjusts Rs/km for the empty drive back from quiet areas, then compares that with your target: at or above = TAKE, within 15% = MAYBE, below = SKIP. The banner shows the verdict word next to the fare.

Honest limits: the starting busy/quiet table is a guess (no real data), place coordinates are approximate, and only addresses naming a known area are recognised ("Raja Janak Marg 32" alone is "destination unknown" and is judged on Rs/km only). Shared counts improve it slowly, and only as far as drivers actually take screenshots.

Shared data: one Firestore document `shared/stats` holds counters only (`o_<place>_<slot>` = requests seen picking up there, `d_...` = dropping there; 12 time slots). No addresses, shop names, fares or driver ids are sent. The phone keeps a local copy (stats.json), uploads its own counts every ~6 h and downloads the totals every ~12 h, only when the app is opened online. Drop-off text is kept in this phone's History only.

Owner setup: create the document `shared/stats` once (any field, e.g. `v = 1`) and publish these rules (they replace the earlier ones):

```
rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {
    function approved() {
      return request.auth != null
        && exists(/databases/$(database)/documents/drivers/$(request.auth.uid))
        && get(/databases/$(database)/documents/drivers/$(request.auth.uid)).data.get('active', true) != false
        && (!('expiresAt' in get(/databases/$(database)/documents/drivers/$(request.auth.uid)).data)
            || get(/databases/$(database)/documents/drivers/$(request.auth.uid)).data.expiresAt > request.time);
    }
    match /drivers/{uid} {
      allow read: if request.auth != null && request.auth.uid == uid
        && (resource == null || !('expiresAt' in resource.data) || resource.data.expiresAt > request.time);
      allow write: if false;
    }
    match /shared/{doc} {
      allow read: if approved();
      allow create, update: if approved() && request.resource.data.size() < 5000;
      allow delete: if false;
    }
  }
}
```

Trust note: any approved driver's phone can write to `shared/stats`, and the rules cannot limit how big an increment is. A driver (or a patched APK) could skew the numbers. You can reset the document to wipe it.

## When it says it can't read a request

- The app reads the whole screenshot first. If only the two map distance bubbles failed, it re-reads the map enlarged, then colour-inverted, and tries again before giving up.
- If the pickup bubble isn't on the map (you are at the pickup), it takes the trip distance from the one remaining bubble, unless that bubble is within 0.5 km of the pickup value, because then it can't tell which one it is.
- Every screenshot now gets a banner: the result, "Couldn't read this request", or "No ride request found". If still unreadable: History > tap the entry > Copy text, and send that text with the screenshot to Claude.

## Phone setup (once)

0. Sign in.
1. Open Ride Calc > Home > Setup > Allow (notifications and photos).
2. Settings: vehicle (Bike/Car), mileage, today's petrol price, target, commission.
3. Home > Start watching.
4. Take a screenshot of a ride request. The banner should appear in about a second or two.

## If no banner pops up

- Phone settings > Apps > Ride Calc > Notifications > "Ride result": allow pop-up / floating notifications.
- Settings > Notification style > "Separate banner". The default single-notification style updates the always-on notification, and some phones don't pop up for updates. The separate style posts the result as its own alert. **Which one works on your phone is untested.**
- Battery: set Ride Calc to "No restrictions" so the phone doesn't stop the watcher.

## Notification detail

Settings > Notification detail: Simple (default: fares, Rs/km, target), Detailed (adds distances, minutes, fuel, net, Rs/hour), or Custom (six switches). The banner is always just the Accept fare's Rs/km.

## History

Every screenshot read is listed with its rate, colour and time. Tap an entry for all fares, fuel, target and the text OCR read. Raw text is kept only for the newest 10 ride requests, and never for screenshots that weren't ride requests. Clear history wipes it.

## Deleting screenshots (optional, careful)

Default is **Dry run**: History says "would delete Screenshot_xxx"; nothing is deleted and the notification never mentions it. Keep Dry run until History has named the right file about ten times, then switch to On (and grant All files access for silent deletion).

It deletes exactly one file, the screenshot it just read, only if: the read succeeded, the file is in a Screenshots folder, named "Screenshot...", an image, under 25 MB, and under 2 minutes old. Not-a-ride screenshots are never touched.

## Known limits

- The parser expects the standard inDrive request layout (two map distance bubbles and the card pickup distance). If anything doesn't match it refuses rather than guess, and History says why.
- If you screenshot while the app's own banner is showing, the banner text is ignored (top of the screen and anything that looks like this app's own text).
- Login for other drivers is not built yet.
- inDrive support told you overlays and third-party tools on top of their app can get accounts restricted. This app uses none of those, but it is still a third-party tool and I can't promise how inDrive will treat it.
