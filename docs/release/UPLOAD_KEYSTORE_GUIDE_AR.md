# إنشاء مفتاح الرفع (Upload keystore) على جهازك أنت

هذا الدليل يُنفَّذ على حاسوب حميد الشخصي. لا تُرسل الملف ولا كلمات السر في محادثة، ولا تضعها في المستودع. تنبيه: كاتب هذا الدليل لم يشغّل الأوامر بنفسه. جرّبها أول مرة على مجلد تجريبي، وإن اختلف شيء عندك فاتبع رسالة الأداة.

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
   - اترك Google هو من ينشئ ويحتفظ بمفتاح توقيع التطبيق، وهذا الملف عندك هو مفتاح الرفع فقط. لو ضاع أو تسرّب يمكن طلب إعادة تعيينه من Play، أما مفتاح توقيع التطبيق فلا يمكن استبداله بهذه الطريقة. لا ترفع هذا الملف إلى Google كمفتاح توقيع.
   - **قاعدة رمز الهاتف:** رمز الهاتف يتغير حسب مفتاح توقيع النسخة المثبتة. نسخة Play تُوقَّع بمفتاح Google، والنسخة التي تثبتها من ملف APK أو من بناء تجريبي توقَّع بمفتاح آخر، فيظهر لها رمز مختلف على نفس الهاتف. لذلك أصدر المفتاح فقط من الرمز الظاهر في النسخة التي سيثبّتها المشتري فعلًا. لمشتري Play خذ الرمز من نسخة مثبتة من Play (الاختبار الداخلي Internal testing)، وليس من ملف APK.

## ربطه بالبناء (متغيرات بيئة فقط)
على لينكس أو ماك (في الطرفية نفسها قبل البناء، واكتب كلمة السر عند الطلب بدل كتابتها في السجل):
```
export QAYYID_KEYSTORE_FILE="$HOME/qayyid-keys/qayyid-upload.jks"
export QAYYID_KEY_ALIAS="qayyid-upload"
read -s QAYYID_KEYSTORE_PASSWORD; export QAYYID_KEYSTORE_PASSWORD
read -s QAYYID_KEY_PASSWORD; export QAYYID_KEY_PASSWORD
./gradlew :app:bundleRelease
```
على ويندوز PowerShell (يعمل على Windows PowerShell 5 وعلى PowerShell 7). كلمة السر تُكتب عند الطلب فقط، ولا تظهر على الشاشة ولا تدخل سجل الأوامر. المتغيرات تبقى في هذه النافذة فقط، فاترك النافذة مفتوحة حتى ينتهي البناء:
```
$env:QAYYID_KEYSTORE_FILE="C:\Users\<اسمك>\qayyid-keys\qayyid-upload.jks"
$env:QAYYID_KEY_ALIAS="qayyid-upload"
function Read-Secret($prompt) {
  $s = Read-Host -Prompt $prompt -AsSecureString
  $b = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($s)
  try { [Runtime.InteropServices.Marshal]::PtrToStringBSTR($b) } finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($b) }
}
$env:QAYYID_KEYSTORE_PASSWORD = Read-Secret "Keystore password"
$env:QAYYID_KEY_PASSWORD = Read-Secret "Key password"
.\gradlew.bat :app:bundleRelease
```
بعد البناء أغلق النافذة، أو امسح المتغيرات: `Remove-Item Env:QAYYID_KEYSTORE_PASSWORD, Env:QAYYID_KEY_PASSWORD`.
(إن كان keytool قد طلب كلمة سر واحدة للملف والمفتاح فهما نفس القيمة.) الناتج: `app/build/outputs/bundle/release/app-release.aab`. إن لم تضبط المتغيرات الأربعة يُبنى الإصدار غير موقّع ولا يمكن رفعه.

## قبل أول رفع
- تأكد أن `applicationId` هو `app.qayyed` (قرار المالك، وبعد النشر لا يتغير أبدًا) وراجع القرار OD-28.
- ارفع `versionCode` مع كل رفع (يجب أن يزيد دائمًا).
- جرّب نسخة release على هاتف حقيقي (فتح قاعدة البيانات المشفرة، النسخ الاحتياطي، البصمة) لأن تصغير R8 لم يُشغَّل بعد.
