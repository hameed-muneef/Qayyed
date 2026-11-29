# إنشاء مفتاح الرفع (Upload keystore) على جهازك أنت

هذا الدليل يُنفَّذ على حاسوب حميد الشخصي. لا تُرسل الملف ولا كلمات السر في محادثة، ولا تضعها في المستودع. (Draft: commands not run by the author.)

## لماذا
Google Play يوقّع التطبيق النهائي بمفتاحه (Play App Signing). أنت تحتاج فقط «مفتاح رفع» تثبت به أن الإصدار منك. إن ضاع يمكن طلب إعادة تعيينه من Play، لكن الأفضل ألا يضيع.

## الخطوات (ويندوز أو ماك أو لينكس)
1. ثبّت JDK 17 إن لم يكن موجودًا (يأتي مع Android Studio في مجلد jbr). افتح الطرفية (Terminal / PowerShell).
2. اختر مجلدًا خاصًا خارج مجلد المشروع، مثل `~/qayyid-keys` (على ويندوز: `C:\Users\<اسمك>\qayyid-keys`). أنشئه.
3. نفّذ الأمر التالي (سيسألك keytool عن كلمة السر مرتين، ثم عن الاسم والمدينة. اكتب كلمة سر طويلة لا تستعملها في مكان آخر). لا تكتب كلمة السر داخل الأمر:
   ```
   keytool -genkeypair -v -keystore qayyid-upload.jks -alias qayyid-upload -keyalg RSA -keysize 2048 -validity 10000
   ```
4. احفظ الملف وكلمة السر في مدير كلمات سر، وانسخ الملف إلى نسخة احتياطية ثانية (فلاش أو تخزين مشفر). بدون الملف وكلمة السر لا تستطيع رفع تحديثات إلا بطلب إعادة تعيين من Play.
5. تحقق من الملف (يطلب كلمة السر): `keytool -list -v -keystore qayyid-upload.jks`
6. عند إنشاء التطبيق في Play Console اختر Play App Signing (الافتراضي) وارفع حزمة `.aab` الموقّعة بمفتاحك.

## ربطه بالبناء (متغيرات بيئة فقط)
على لينكس أو ماك (في الطرفية نفسها قبل البناء، واكتب كلمة السر عند الطلب بدل كتابتها في السجل):
```
export QAYYID_KEYSTORE_FILE="$HOME/qayyid-keys/qayyid-upload.jks"
export QAYYID_KEY_ALIAS="qayyid-upload"
read -s QAYYID_KEYSTORE_PASSWORD; export QAYYID_KEYSTORE_PASSWORD
read -s QAYYID_KEY_PASSWORD; export QAYYID_KEY_PASSWORD
./gradlew :app:bundleRelease
```
على ويندوز PowerShell:
```
$env:QAYYID_KEYSTORE_FILE="C:\Users\<اسمك>\qayyid-keys\qayyid-upload.jks"
$env:QAYYID_KEY_ALIAS="qayyid-upload"
$env:QAYYID_KEYSTORE_PASSWORD = Read-Host -AsSecureString | ConvertFrom-SecureString -AsPlainText
$env:QAYYID_KEY_PASSWORD = $env:QAYYID_KEYSTORE_PASSWORD
.\gradlew.bat :app:bundleRelease
```
(إن كان keytool قد طلب كلمة سر واحدة للملف والمفتاح فهما نفس القيمة.) الناتج: `app/build/outputs/bundle/release/app-release.aab`. إن لم تضبط المتغيرات الأربعة يُبنى الإصدار غير موقّع ولا يمكن رفعه.

## قبل أول رفع
- غيّر `applicationId` (حاليًا `app.qayyid` مؤقت، وبعد النشر لا يتغير أبدًا) وراجع القرار OD-28.
- ارفع `versionCode` مع كل رفع (يجب أن يزيد دائمًا).
- جرّب نسخة release على هاتف حقيقي (فتح قاعدة البيانات المشفرة، النسخ الاحتياطي، البصمة) لأن تصغير R8 لم يُشغَّل بعد.
