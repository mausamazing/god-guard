# Firebase Setup Guide (Free Spark Plan — ~5 minutes)

God Guard runs fully offline without Firebase. Follow these steps whenever you're ready to enable **remote Admin control** for your friend's Redmi 8 (zero billing card required).

## 1. Create the Project (Spark Free)
1. Go to [Firebase Console](https://console.firebase.google.com/) and click **Create a project**.
2. Name it (e.g. `god-guard-sync`). Leave Google Analytics off (not needed).
3. Verify the plan badge at the bottom-left says **Spark** (free).

## 2. Enable Authentication
1. Left menu → **Build → Authentication → Get started**.
2. Under **Sign-in method**, enable:
   - **Email/Password** (used once for your Admin login)
   - **Anonymous** (used automatically for each Managed Device's restricted `deviceUid`)
3. Under **Users**, click **Add user** and create your Admin email & strong password.

## 3. Create Cloud Firestore & Deploy Security Rules
1. Left menu → **Build → Firestore Database → Create database**.
2. Choose **Start in production mode** and pick the closest region (e.g., `asia-south1` for India).
3. Open the **Rules** tab, paste the entire contents of `firestore.rules` from this repository, and click **Publish**.

## 4. Register the Android App & Download `google-services.json`
1. Project Overview → click the **Android** icon (`</>`).
2. Android package name: **`com.godguard.app`** (must match exactly).
3. Download **`google-services.json`** and place it at:
   ```
   God Guard/app/google-services.json
   ```
   *(Already listed in `.gitignore` so it won't be committed.)*

## 5. Rebuild & Install
Run:
```powershell
.\gradlew.bat assembleDebug
```
God Guard automatically detects `app/google-services.json`, flips `BuildConfig.FIREBASE_CONFIGURED` to `true`, and activates the live Admin Panel & remote sync.

## 6. First-Time Binding on the Two Phones
- **Your S25 Ultra:** choose **This is my phone (Standard / Admin)** → open the **Admin** tab → sign in with your Admin email & password. Your S25 Ultra's *own* locks remain strictly local.
- **Friend's Redmi 8:** during setup (done by you beforehand), choose **Set up as Managed Device** → enter your Admin email & password once + give it a friendly name (e.g. `"Redmi 8"`). The app immediately switches to a restricted device ID, signs out your Admin account, and shows the calm *"Managed by your accountability partner"* banner.
