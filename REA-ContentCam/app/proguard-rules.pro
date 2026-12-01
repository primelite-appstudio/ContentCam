# Keep CameraX & Camera2 interop classes
-keep class androidx.camera.camera2.** { *; }
-keep class androidx.camera.core.** { *; }
-keep class androidx.camera.lifecycle.** { *; }

# Keep MediaCodec / OpenGL callbacks if invoked via JNI or reflection
-keepclassmembers class com.rea.contentcam.encoder.** { *; }
-keepclassmembers class com.rea.contentcam.gl.** { *; }

# Keep AndroidX Media3
-keep class androidx.media3.** { *; }
