AlHawary Payroll

Android application for AlHawary Contracting Company.

Features:

- Worker management and personal information.
- Attendance and absence tracking.
- Automatic salary calculations.
- Overtime and advances management.
- Weekly payroll records and history.
- Arabic user interface.

Developed for AlHawary Contracting Company.


## Android build

The Android APK is built by the GitHub Actions workflow `.github/workflows/android.yml`. The current package ID is `com.alhawary.payroll.archive2027.v2`, so it installs as a separate app and does not overwrite an existing Al-Hawary app. Existing app data is not automatically transferred between Android package IDs; keep the previous app installed and export/import a verified backup if you need the same worker records in this separate installation.
