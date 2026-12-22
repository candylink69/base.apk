base.apk
│
├── AndroidManifest.xml            # यहाँ चुनी हुई Permissions, Foreground Service Type और Features पैच होंगे
├── classes.dex                    # कंपाइल्ड कोड:
│   ├── MainActivity               # WebView, Back History, Exit Dialog, Runtime Permission Launcher
│   ├── SplashActivity             # Splash screen (if enabled)
│   ├── BackgroundService          # Foreground Service (Special Use) + Notification Channel
│   ├── PermissionManager          # shell_config से लिस्ट पढ़कर launch/runtime permission मांगना
│   └── WebAppInterface            # JS Bridge (saveToGallery, notify, location आदि)
│
├── res/
│   ├── layout/activity_main.xml
│   ├── values/strings.xml         # Exit dialog के Yes/No/Message strings
│   └── xml/                       # FileProvider, network security config
│
└── assets/
    ├── www/                       # यूज़र की HTML/CSS/JS/PDF
    └── shell_config.json          # [यहाँ ये फ़्लैग्स होंगे]
        ├── permissions: {
        │     "ask_at_launch": true/false,
        │     "manifest_permissions": [...],
        │     "runtime_permissions": [...],
        │     "max_sdk_overrides": {...}
        │   }
        ├── navigation: {
        │     "back_history_navigation": true,
        │     "exit_confirmation_dialog": true,
        │     "exit_title": "Do you want to exit?",
        │     "exit_yes": "Yes",
        │     "exit_no": "No"
        │   }
        └── background: {
              "pause_sound_in_background": true/false,
              "keep_running_in_background": true/false,
              "service_type": "specialUse"
            }
