# SQLCipher (net.zetetic:sqlcipher-android): its native library calls back into these Java classes by name.
# Without this rule R8 renames them and the encrypted database fails to open in the release build only.
-keep class net.zetetic.database.** { *; }
-keep interface net.zetetic.database.** { *; }

# Room, androidx.biometric, Compose and Material3 ship their own consumer rules; nothing to add for them.
# Room's generated classes (*_Impl) are found by name; the Room library rule keeps them.

# Keep line numbers for readable crash traces from the Play Console, but hide the original file name.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
