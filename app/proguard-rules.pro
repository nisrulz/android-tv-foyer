# R8 keep rules. The manifest names these classes, so R8 cannot see them.
-dontwarn org.jetbrains.annotations.**
-keep class app.github.nisrulz.foyer.tv.MainActivity { *; }
-keep class app.github.nisrulz.foyer.tv.SlideshowActivity { *; }
-keep class app.github.nisrulz.foyer.tv.SendActivity { *; }
-keep class app.github.nisrulz.foyer.tv.BootReceiver { *; }
-keep class app.github.nisrulz.foyer.tv.PhotoServer { *; }
-keep class app.github.nisrulz.foyer.tv.PhotoStore { *; }
-keep class app.github.nisrulz.foyer.tv.QrCode { *; }
