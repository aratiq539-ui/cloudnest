Optional: your own TDLib build

Phone-number login uses the prebuilt TDLib that Gradle downloads from Maven Central
(io.github.tdlib-android:core, see app/build.gradle.kts). It is a community build, not made by Telegram.
Telegram's TDLib handles your login session, so for anything serious build it yourself from
https://github.com/tdlib/td (example/android) and put the .aar in this folder.

To use only your own AAR, add  useTdlib=false  to gradle.properties.
The AAR must contain org.drinkless.tdlib.JsonClient, or org.drinkless.tdlib.Client with TdApi, plus the native libraries.
