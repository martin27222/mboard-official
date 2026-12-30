# WHY: Name im Vertrag mit der Tastatur (VoiceContract.SERVICE); das Manifest hält ihn schon, hier ausdrücklich
-keep class io.github.martin27222.mboard.voice.VoiceService
-keepattributes SourceFile,LineNumberTable
-dontobfuscate
# WHY: die native Bibliothek von sherpa-onnx liest die Felder der Konfiguration über JNI nach Namen; R8 entfernte sonst nur geschriebene Felder
-keep class com.k2fsa.sherpa.onnx.** { *; }
