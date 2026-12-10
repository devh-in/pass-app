-keepattributes *Annotation*, InnerClasses
-keep,includedescriptorclasses class dev.sexywallet.**$$serializer { *; }
-keepclassmembers class dev.sexywallet.** { *** Companion; }

-keep class com.google.ai.edge.litertlm.** { *; }
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# JJ2000: only its codestream pipeline is used; its CLI decoder and viewer reference AWT, which Android lacks
-dontwarn java.awt.**
-dontwarn java.applet.**

# ML Kit looks its components up by class through Firebase's component registry; R8 full mode breaks that lookup
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_barcode.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_common.** { *; }
-keep class com.google.firebase.components.** { *; }
