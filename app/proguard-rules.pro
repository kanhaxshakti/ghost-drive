# Ghost Drive: keep TDLib, Media3, and MediaPipe JNI classes intact.
-dontobfuscate
-dontoptimize
-keep class com.ghostsensei.drive.** { *; }
-keep class org.drinkless.tdlib.** { *; }
-keep class com.google.mediapipe.** { *; }
-keep class androidx.media3.** { *; }
-keepattributes SourceFile,LineNumberTable,*Annotation*,InnerClasses,Signature
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**

# v2.2 build: R8 runs in shrink-only mode (no obfuscation, no optimisation) just to drop unused
# library code (mostly the big Material icon set) so the APK stays under 30 MB.
-keep class com.google.protobuf.** { *; }
-keep class * extends com.google.protobuf.GeneratedMessageLite { *; }
-dontwarn com.google.auto.value.**
-dontwarn javax.lang.model.**
-dontwarn com.google.mediapipe.**

# v2.4 on-device editing
-keep class org.tensorflow.lite.** { *; }
-dontwarn org.tensorflow.lite.**
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_subject_segmentation.** { *; }

# Native JNI looks up configuration fields by name.
-keep class com.k2fsa.sherpa.onnx.** { *; }

# Optional PDFBox JPEG2000 codec; current tools never decode/encode JPX via PDFBox.
# This does not add JPEG2000 support. Lock PDF preserves raw streams.
-dontwarn com.gemalto.jp2.JP2Decoder
-dontwarn com.gemalto.jp2.JP2Encoder

-keep class com.ghostsensei.drive.ui.web.RustBlock { *; }
