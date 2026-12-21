# Mi TV Default Launcher Setup & Reset Guide

This guide saves the exact ADB commands used to set **WitcherTV** as the default Home launcher on the **Mi TV (`MiTV_AXSO0`, Android 9)** — and how to safely reset back to the stock Android TV Home screen anytime.

> **Current setup (as of 2026-12-21)**
> - **TV Model:** `MiTV_AXSO0` (device: `dangal`, Android `9`)
> - **Last Known IP:** `192.168.1.112` *(may change if your router reassigns it)*
> - **WitcherTV Version:** `v1.3.2` (`versionCode = 8`)
> - **Active Home Alias:** `com.ghartv.app/.TvHomeAlias`
> - **Disabled Stock Launcher:** `com.google.android.tvlauncher`

---

## 1. Prerequisites (Every Time You Use ADB)
1. Make sure your **Mi TV** and **Windows PC** are on the **same Wi-Fi**.
2. On the TV, open **TV Settings** *(accessible inside WitcherTV via **Settings → TV Home Launcher (TV Only) → Open TV Settings**)*.
3. Turn **ADB Debugging** ON:
   - **Settings → Device Preferences → Developer Options → ADB Debugging → ON**
   - *(If Developer Options is hidden: **Settings → Device Preferences → About → Build**, press **OK** 7 times.)*
4. Check the TV's current IP address (if `192.168.1.112` stops working):
   - **Settings → Network / Wi-Fi → (your Wi-Fi name) → IP address**, OR
   - **Settings → Device Preferences → About → Status → IP address**, OR
   - Your router app (`Connected Devices` → `MiTV` / `AndroidTV`).

---

## 2. Reset Back to Stock Android TV Launcher (Undo)

> **Important:** Re-enable `com.google.android.tvlauncher` **FIRST** before turning off **Use WitcherTV as default TV Home launcher** inside WitcherTV Settings.

Run in **Windows PowerShell** (replace `192.168.1.112` if your TV IP changed):

```powershell
# 1. Connect to the Mi TV
C:\Android\Sdk\platform-tools\adb.exe connect 192.168.1.112:5555

# 2. Re-enable the stock Android TV launcher
C:\Android\Sdk\platform-tools\adb.exe -s 192.168.1.112:5555 shell pm enable com.google.android.tvlauncher

# 3. Restore stock launcher as default Home
C:\Android\Sdk\platform-tools\adb.exe -s 192.168.1.112:5555 shell cmd package set-home-activity com.google.android.tvlauncher/.MainActivity

# 4. Test Home button
C:\Android\Sdk\platform-tools\adb.exe -s 192.168.1.112:5555 shell input keyevent 3
```

Then (optional) open **WitcherTV → Settings → TV Home Launcher (TV Only)** and toggle **Use WitcherTV as default TV Home launcher** → **OFF**.

---

## 3. Set WitcherTV as Default Launcher Again

1. Open **WitcherTV → Settings → TV Home Launcher (TV Only)** and toggle **Use WitcherTV as default TV Home launcher** → **ON** *(enables `com.ghartv.app/.TvHomeAlias`)*.
2. Run in **Windows PowerShell** (replace `192.168.1.112` if your TV IP changed):

```powershell
# 1. Connect to the Mi TV
C:\Android\Sdk\platform-tools\adb.exe connect 192.168.1.112:5555

# 2. Set WitcherTV alias as preferred Home activity
C:\Android\Sdk\platform-tools\adb.exe -s 192.168.1.112:5555 shell cmd package set-home-activity com.ghartv.app/.TvHomeAlias

# 3. Disable stock Android TV launcher (required on Android TV 9 because it has priority=2)
C:\Android\Sdk\platform-tools\adb.exe -s 192.168.1.112:5555 shell pm disable-user --user 0 com.google.android.tvlauncher

# 4. Verify default Home resolves to WitcherTV
C:\Android\Sdk\platform-tools\adb.exe -s 192.168.1.112:5555 shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME

# 5. Test Home button
C:\Android\Sdk\platform-tools\adb.exe -s 192.168.1.112:5555 shell input keyevent 3
```

Expected output of step 4:
```text
com.ghartv.app/.TvHomeAlias
```

---

## 4. Check Current Status Anytime

```powershell
C:\Android\Sdk\platform-tools\adb.exe connect 192.168.1.112:5555
C:\Android\Sdk\platform-tools\adb.exe -s 192.168.1.112:5555 shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME
C:\Android\Sdk\platform-tools\adb.exe -s 192.168.1.112:5555 shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME
```

---

## 5. Emergency Escape (Without PC/ADB)
- Inside **WitcherTV → Settings → TV Home Launcher (TV Only)**:
  - **Open TV Settings** — opens Wi-Fi, Bluetooth, HDMI inputs, Developer Options, Apps.
  - **Other TV Apps** — launches YouTube, Netflix, Prime Video, Play Store, etc.
- Once finished using ADB, you can turn **ADB Debugging** back **OFF** in **Developer Options**.

## 6. Quick Troubleshooting
- **`unauthorized`:** Look at the TV screen and click **Allow** (check *Always allow from this computer*), then re-run the command.
- **`device not found` / cannot connect:** Confirm PC and TV are on the same Wi-Fi, **ADB Debugging** is ON, and the TV's IP address hasn't changed.
- **Phones unaffected:** `.TvHomeAlias` is `android:enabled="false"` by default and **TV Home Launcher (TV Only)** is hidden on phones & tablets.
