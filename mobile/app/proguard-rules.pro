-keepattributes Signature, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations, AnnotationDefault

-keep @kotlinx.serialization.Serializable class com.guardianai.app.** { *; }
-keep class com.guardianai.app.**$$serializer { *; }

-keep class com.guardianai.app.sync.GuardianMessagingService { *; }

-keep,includedescriptorclasses class net.sqlcipher.** { *; }
-keep,includedescriptorclasses interface net.sqlcipher.** { *; }

-keep class com.airbnb.lottie.** { *; }
