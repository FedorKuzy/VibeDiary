# Gson / Model DTOs
-keepattributes Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,Exceptions
-keep class sun.misc.Unsafe { *; }
-keep class com.google.gson.stream.** { *; }
-keep,allowobfuscation,allowshrinking class com.google.gson.reflect.TypeToken
-keep class * extends com.google.gson.reflect.TypeToken
-keep class com.google.gson.JsonElement { *; }
-keep class * extends com.google.gson.JsonElement
-keep class * extends com.google.gson.TypeAdapter
-keep class * implements com.google.gson.TypeAdapterFactory
-keep class * implements com.google.gson.JsonSerializer
-keep class * implements com.google.gson.JsonDeserializer
-keepclassmembers,allowobfuscation class * {
  @com.google.gson.annotations.SerializedName <fields>;
}
-keepclassmembers enum * {
  @com.google.gson.annotations.SerializedName <fields>;
  public static **[] values();
  public static ** valueOf(java.lang.String);
}
-keep class ru.mesh.expressive.data.model.** { *; }
-keep class ru.mesh.expressive.data.remote.** { *; }

# Gson-serialized models, enums, archives, and backup schemas outside data.model/data.remote
-keep class ru.mesh.expressive.data.repository.CdzArchiveRecord { *; }
-keep class ru.mesh.expressive.data.repository.CdzArchiveStats { *; }
-keep class ru.mesh.expressive.data.repository.CdzRefreshPayload { *; }
-keep class ru.mesh.expressive.data.repository.CdzAttemptInfoDto { *; }
-keep class ru.mesh.expressive.data.repository.CdzResultGroupDto { *; }
-keep class ru.mesh.expressive.data.repository.CdzResultTaskDto { *; }
-keep class ru.mesh.expressive.data.repository.CdzAttemptResultResponse { *; }
-keep class ru.mesh.expressive.util.PreLessonAlertConfig { *; }
-keep class ru.mesh.expressive.util.VibeBackupPayload { *; }
-keep class ru.mesh.expressive.util.VibeBackupPreferences { *; }
-keep class ru.mesh.expressive.util.LessonNoteBackup { *; }
-keep class ru.mesh.expressive.util.CachedDayMenu { *; }
-keep class ru.mesh.expressive.util.MealsNotificationConfig { *; }
-keep class ru.mesh.expressive.util.ThemeShareConfig { *; }
-keep class ru.mesh.expressive.util.MoskvenokQrScheduleConfig { *; }
-keep class ru.mesh.expressive.service.CdzBackgroundSolveService$CdzSolvedRecord { *; }
-keep class ru.mesh.expressive.service.CdzBackgroundSolveService$BgCdzWorkItem { *; }
-keep class ru.mesh.expressive.service.CdzBackgroundSolveService$BgCdzResultEntry { *; }
-keep class ru.mesh.expressive.service.CdzBackgroundSolveService$BgLiveSolveStatus { *; }
-keep class ru.mesh.expressive.feature.cdz.CdzMagicAutoSettings { *; }
-keep class ru.mesh.expressive.feature.cdz.CdzCustomTemplate { *; }
-keep class ru.mesh.expressive.feature.cdz.CdzPromptMode { *; }
-keep class ru.mesh.expressive.data.local.ExternalAiTarget { *; }
-keep class ru.mesh.expressive.data.local.CustomWidgetStyle { *; }
-keep class ru.mesh.expressive.data.local.CustomWidgetConfig { *; }
-keep class ru.mesh.expressive.data.local.ScheduleNotifyDeliveryMode { *; }
-keep class ru.mesh.expressive.data.local.SubjectReplacementIgnoreRule { *; }
-keep class ru.mesh.expressive.data.local.VibeAdvancedSettings { *; }
-keep class ru.mesh.expressive.widget.CustomWidgetSnapshot { *; }
-keep class ru.mesh.expressive.util.PendingScheduleChange { *; }
-keep class ru.mesh.expressive.util.ScheduleChangeKind { *; }
-keep class ru.mesh.expressive.data.study.FlashcardDeck { *; }
-keep class ru.mesh.expressive.data.study.FlashcardItem { *; }
-keep class ru.mesh.expressive.data.study.FlashcardsStorePayload { *; }
-keep class ru.mesh.expressive.data.study.** { *; }
-keep class ru.mesh.expressive.data.notifications.EveningBackpackPayload { *; }
-keep class ru.mesh.expressive.data.notifications.CachedHotPointSnapshot { *; }
-keep class ru.mesh.expressive.data.notifications.** { *; }
-keep class ru.mesh.expressive.data.repository.MoskvenokSnapshot { *; }
-keep class ru.mesh.expressive.data.repository.MoskvenokRepository$CachedMoskvenokFieldDto { *; }
-keep class ru.mesh.expressive.data.repository.MoskvenokRepository$CachedMoskvenokSnapshotDto { *; }
-keep class ru.mesh.expressive.data.repository.AutoClaimStarsResult { *; }
-keep class ru.mesh.expressive.feature.marks.ClassWorkInferenceResult { *; }
-keep class ru.mesh.expressive.feature.marks.InferredClassmateWorkMark { *; }
-keep class ru.mesh.expressive.feature.marks.InferenceConfidence { *; }
-keep class ru.mesh.expressive.feature.marks.ClassWorkInferenceStatus { *; }
-keep class ru.mesh.expressive.util.LessonSilenceSlot { *; }
-keep class ru.mesh.expressive.util.LessonSilenceAction { *; }
-keep class ru.mesh.expressive.util.LessonSilenceAlarmEvent { *; }

# Retrofit 2 + R8 Full Mode (required for Kotlin suspend Continuation<Response<T>> signatures)
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keep class kotlin.coroutines.Continuation { *; }
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement
-dontwarn javax.annotation.**
-dontwarn retrofit2.Platform$Java8
-keep,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-keepclassmembers,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-if interface * { @retrofit2.http.* <methods>; }
-keep,allowobfuscation interface <1>
-if interface * { @retrofit2.http.* <methods>; }
-keep,allowobfuscation class * implements <1>

# OkHttp / Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.naming.**

# WebView JavascriptInterface bridge
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Compile-only ErrorProne annotations referenced by Tink / Jetpack Security Crypto
-dontwarn com.google.errorprone.annotations.**
