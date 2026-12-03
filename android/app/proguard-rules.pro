-keepattributes Signature
-keep class com.hydro.reedance.data.** { *; }
# BouncyCastle: only the lightweight crypto API (AES-GCM, Ed25519) is used. Its LDAP cert-store
# classes reference javax.naming, which Android does not have; without this R8 can stop a release build.
-dontwarn javax.naming.**
