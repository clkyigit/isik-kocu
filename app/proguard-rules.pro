# ML Kit ve CameraX kendi kurallarını getirir; ek kural gerekmiyor.

# Credential Manager / Google ile giriş
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** { *; }
-keep class com.google.android.libraries.identity.googleid.** { *; }
