# FocusPulse — Quick Task Reminder & Habit Tracker (Android)

Native Android (Kotlin) app with:
- Instant Quick Capture with Urgent / High / Normal priority
- Single-Task Focus spotlight ("One task at a time")
- Hourly Floating Over-App Pop-Up (`SYSTEM_ALERT_WINDOW`) that appears over any open app
- Daily Habit Tracker with streaks
- Quiet Hours (10:30 PM – 6:30 AM) + Malayalam / English UI toggle

## How to Build the APK on GitHub Actions (No Android Studio Needed)

1. Unzip `FocusPulse-Android-APK-Project.zip` on your computer or phone.
2. Create a new repository on GitHub (e.g. `focuspulse-app`).
3. Upload all extracted files (including the hidden `.github/workflows/build-apk.yml` folder) to the `main` branch.
4. Open the **Actions** tab in your GitHub repository — the **Build FocusPulse APK** workflow will run automatically (~2 minutes).
5. Click the completed workflow run and download **FocusPulse-APK** under **Artifacts**.
6. Unzip it to get `FocusPulse.apk` and install it on your Android phone.

## First-Time Setup on Your Phone
1. Open **FocusPulse** and tap **Enable** on the amber banner (or go to **Settings → Grant 'Display Over Other Apps'**).
2. Allow notifications when prompted.
3. Add your tasks and tap **Test Over-App Pop-Up Now** to verify the floating reminder!
