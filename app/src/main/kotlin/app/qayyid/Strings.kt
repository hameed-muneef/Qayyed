package app.qayyid

/**
 * Draft Arabic copy, all in one place so it can be reviewed by a native speaker and moved to string
 * resources (OD-21). Plain words, no accounting terms.
 */
object S {
    const val appName = "قَيِّد"
    const val tagline = "دفتر ديونك، في جيبك"
    const val welcome1 = "بياناتك على هذا الهاتف فقط"
    const val welcome2 = "يعمل بدون إنترنت"
    const val welcome3 = "نسخة احتياطية مشفرة بيدك أنت"
    const val start = "ابدأ"
    const val restoreFromBackup = "استرجاع من نسخة"
    const val shopName = "اسم المحل"
    const val country = "الدولة"
    const val currencyNote = "عملة المحل تُحدد حسب الدولة. تقدر تغيّرها لاحقًا من الإعدادات."
    const val next = "متابعة"
    const val required = "هذا الحقل مطلوب"
    const val home = "الرئيسية"
    const val customers = "العملاء"
    const val suppliers = "الموردون"
    const val collection = "التحصيل"
    const val more = "المزيد"
    const val owedToYou = "لك عند العملاء"
    const val youOwe = "عليك للموردين"
    const val newDebt = "دين جديد"
    const val recordPayment = "تسجيل دفعة"
    const val recent = "آخر الحركات"
    const val emptyHome = "ما في حركات لسه. أضف أول عميل وابدأ."
    const val addFirstCustomer = "أضف أول عميل"
    const val search = "بحث بالاسم أو الرقم"
    const val newCustomer = "+ عميل جديد"
    const val newSupplier = "+ مورد جديد"
    const val emptyCustomers = "ما عندك عملاء لسه"
    const val emptySuppliers = "ما عندك موردين لسه"
    const val name = "الاسم"
    const val phone = "رقم الهاتف (اختياري)"
    const val alsoSupplier = "هو مورد أيضًا"
    const val alsoCustomer = "هو عميل أيضًا"
    const val save = "حفظ"
    const val back = "رجوع"
    const val debt = "دين"
    const val payment = "دفعة"
    const val reversal = "إلغاء قيد"
    const val cancelled = "ملغى"
    const val remaining = "المتبقي"
    const val settled = "لا يوجد دين"
    const val saveDebt = "حفظ الدين"
    const val savePayment = "حفظ الدفعة"
    const val amount = "المبلغ"
    const val note = "ملاحظة (اختياري)"
    const val fullAmount = "المبلغ كامل"
    const val chooseParty = "اختر الشخص"
    const val currency = "العملة"
    const val saved = "تم الحفظ"
    const val newBalance = "الرصيد الآن"
    const val undo = "تراجع"
    const val done = "تم"
    const val cancelEntry = "إلغاء القيد"
    const val cancelExplain = "القيد ما بيتحذف. بيتسجل قيد إلغاء ويبقى القيد القديم ظاهر في السجل."
    const val comingSoon = "قريبًا"
    const val notDone = "هذا القسم لم يُبنَ بعد"
    const val errGeneric = "ما قدرنا نحفظ. بياناتك كما هي. حاول مرة ثانية."
    const val errAmount = "اكتب مبلغًا أكبر من صفر"
    const val errTooBig = "المبلغ كبير جدًا"
    const val errAlreadyCancelled = "هذا القيد ملغى من قبل"
    const val errHasPayments = "فيه دفعات مرتبطة بهذا الدين. ألغِ الدفعة أولًا."
    const val details = "تفاصيل الحركة"
    const val reference = "الرقم"
    const val date = "التاريخ"
    const val total = "المبلغ"
    const val backupSoon = "النسخ الاحتياطي"

    val countries = listOf(
        Triple("YE", "اليمن", "YER"), Triple("EG", "مصر", "EGP"),
        Triple("SA", "السعودية", "SAR"), Triple("AE", "الإمارات", "AED"),
    )
    fun currencyName(code: String) = when (code) {
        "YER" -> "ريال يمني"; "EGP" -> "جنيه مصري"; "SAR" -> "ريال سعودي"; "AED" -> "درهم إماراتي"; else -> code
    }
}
