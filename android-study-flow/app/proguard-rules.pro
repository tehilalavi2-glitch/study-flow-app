# Keep Room entities & DAOs
-keep class il.studyflow.app.data.** { *; }
-keep class il.studyflow.app.ui.BarChartView { *; }
-keep class il.studyflow.app.timer.** { *; }
-keepattributes Signature, InnerClasses, EnclosingMethod
-keepattributes *Annotation*
-dontwarn kotlin.reflect.**
-dontwarn java.lang.invoke.**
