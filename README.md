# SchoolHub

SchoolHub is a native Android WebView client for `https://iu.cmcu.edu.vn`. It
keeps Microsoft authentication in-app and adds bottom navigation, dark styling,
pull-to-refresh, offline recovery, and a mobile timetable view.

## Build

Requirements: JDK 17 and Android SDK Platform 35.

```shell
./gradlew assembleDebug
./gradlew test
```

Only the university portal and Microsoft authentication hosts are allowed to
navigate inside the WebView. Other links are handed to the device browser.
