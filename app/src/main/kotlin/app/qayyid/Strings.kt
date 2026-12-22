package app.qayyid

import app.qayyid.domain.LedgerError
import app.qayyid.domain.ShopName

/**
 * Draft Arabic copy, all in one place so it can be reviewed by a native speaker and moved to string
 * resources (OD-21). Plain words, no accounting terms.
 */
object S {
    const val appName = "قيّد"
    const val tagline = "دفتر ديونك، في جيبك"
    const val welcome1 = "بياناتك على هذا الهاتف فقط"
    const val welcome2 = "يعمل بدون إنترنت"
    const val welcome3 = "نسخة احتياطية مشفرة بيدك أنت"
    const val start = "ابدأ"
    const val restoreFromBackup = "استرجاع من نسخة"
    const val shopName = "اسم المحل"
    const val shopNameEdit = "تعديل اسم المحل"
    const val shopNameBad = "اكتب الاسم في سطر واحد بدون رموز غير مرئية"
    const val country = "الدولة"
    const val currencyNote = "تُحدَّد عملة المحل حسب الدولة. يمكنك تغييرها لاحقًا من الإعدادات."
    const val next = "متابعة"
    const val required = "هذا الحقل مطلوب"
    const val home = "الرئيسية"
    const val customers = "العملاء"

    /** The search screen's first role chip: no role filter. Same word in both books. */
    const val searchRoleAll = "الكل"
    const val suppliers = "الموردون"
    const val collection = "التحصيل"
    /** The business bar's fourth tab, the owner's word (12 Dec 2026): one place for what people owe and what the shop owes. */
    const val debts = "ديون"
    /**
     * The two views inside «ديون». The owner's words on 12 Dec 2026 were «دين لي» and «دين علي»; on 15 Dec 2026 he changed the pair to
     * «دين لك» and «دين عليك» ("خليها دين لك ودين عليك"), and these are his words verbatim.
     */
    const val debtForMeTab = "دين لك"
    const val debtOnMeTab = "دين عليك"
    const val debtsOpenTotal = "المفتوح"
    const val debtsNoOpen = "لا يوجد مفتوح في هذا الاتجاه"
    /**
     * The two modes as the owner reads them. A notification title carries one, because the body names customers and a lock screen must
     * say which book it is about. The two mode names are approved by the owner (2026-12-06), as are the personalBackupPrompt* and
     * remindAgain* strings in this file.
     */
    const val modeBusiness = "الوضع التجاري"

    // PROVISIONAL WORDING, awaiting Hameed: the first-run question and its one line of explanation. The two buttons use the mode
    // names above, which are approved. Remove this marker when he approves these two.
    const val modeChoiceTitle = "كيف ستستخدم قيّد؟"
    const val modeChoiceNote = "الاختيار يحدد الدفتر الذي يُنشأ أولًا. لك دفتران، وتنتقل بينهما متى شئت من الشريحة في أعلى الشاشة."
    const val modePersonal = "الوضع الشخصي"
    fun reminderTitle(modeName: String) = collection + " - " + modeName
    const val more = "المزيد"
    const val collectionEmpty = "لا يوجد عميل عليه دين الآن"
    // "Who do I remind today". Wording approved by the owner, the three remindAgain* strings included (2026-12-06).
    const val remindTodayTitle = "من أذكّره اليوم"
    const val remindTodayNote = "الأقدم دينًا أولًا. اضغط الزر لفتح واتساب، ولا يُرسل شيء حتى تضغط إرسال."
    const val remindTodayEmpty = "لا أحد يحتاج تذكيرًا اليوم"
    const val remindTodayButton = "تذكير"
    fun remindTodayButtonDesc(name: String) = "إرسال تذكير إلى $name عبر واتساب"
    const val remindNoPhone = "أضف رقم الهاتف لتذكيره"
    const val remindOpened = "تم فتح واتساب"
    fun remindLast(daysAgoText: String) = "آخر تذكير: $daysAgoText"
    const val remindDaysSetting = "مدة التذكير (بالأيام)"
    const val remindAgainTitle = "تذكير آخر؟"
    fun remindAgainText(daysAgoText: String) = "آخر تذكير: $daysAgoText. هل تريد فتح واتساب مرة أخرى؟"
    const val remindAgainYes = "فتح واتساب"
    // Repayment badge. Wording approved by Hameed as proposed.
    const val badgeCommitted = "ملتزم"
    const val badgeSlight = "متأخر قليلًا"
    const val badgeFollowUp = "يحتاج متابعة"
    const val badgeTitle = "عادة السداد"
    fun badgeDays(n: Long) = if (n <= 0L) "في اليوم نفسه" else if (n == 1L) "يوم واحد" else if (n == 2L) "يومان" else if (n <= 10L) "$n أيام" else "$n يومًا"
    fun badgeAvgLine(n: Long) = "متوسط السداد: " + badgeDays(n)
    fun badgeOldestLine(n: Long) = "أقدم دين: " + badgeDays(n)
    fun badgeUsual(n: Long) = "يسدّد عادةً خلال " + badgeDays(n)
    const val badgeNoHistory = "لا توجد بيانات كافية للتقدير"
    const val badgeInfoLink = "كيف يُحسب هذا؟"
    val badgeInfoLines = listOf(
        "يقارن قيّد المدة التي يستغرقها هذا العميل عادةً في السداد بعمر أقدم دين لم يُسدَّد بعد. الحساب يتم على هاتفك فقط ولا يُرسل إلى أحد.",
        "ملتزم: أقدم دين ضمن مدته المعتادة.",
        "متأخر قليلًا: تجاوز مدته المعتادة، لكن ليس كثيرًا.",
        "يحتاج متابعة: تجاوز مدته المعتادة بوضوح.",
        "تُخصم الدفعات من أقدم دين، والحساب لكل عملة على حدة.",
        "لا تظهر إشارة قبل أن يسدّد العميل 3 ديون على الأقل.",
        "هذه إشارة تقديرية تساعدك على التذكير، وليست حكمًا على العميل.",
    )
    fun badgeWord(st: app.qayyid.domain.RepaymentBadge.State) = when (st) {
        app.qayyid.domain.RepaymentBadge.State.COMMITTED -> badgeCommitted
        app.qayyid.domain.RepaymentBadge.State.SLIGHT -> badgeSlight
        app.qayyid.domain.RepaymentBadge.State.FOLLOW_UP -> badgeFollowUp
        app.qayyid.domain.RepaymentBadge.State.NO_HISTORY -> badgeNoHistory
    }
    const val collectionNote = "الأقدم أولًا. العمر تقدير: الدفعات تُخصم من أقدم دين."
    fun daysAgo(n: Long) = if (n <= 0L) "اليوم" else if (n == 1L) "منذ يوم" else if (n == 2L) "منذ يومين" else if (n <= 10L) "منذ $n أيام" else "منذ $n يومًا"
    const val hello = "مرحبًا"
    const val splitOwedToMe = "لك"
    const val splitIOwe = "عليك"
    const val log = "السجل"
    const val ratesTitle = "أسعار الصرف"
    const val estTotal = "الإجمالي التقديري"
    const val estNote = "تقدير بسعر الصرف الذي أدخلته، لا يغيّر حساباتك"
    const val estMissing = "غير محسوب (بدون سعر):"
    const val estSetRate = "حدّد سعر الصرف"
    const val rateSave = "حفظ السعر"
    const val rateInvalid = "اكتب رقمًا أكبر من صفر"
    const val rateSetOn = "تاريخ السعر"
    const val rateNone = "لم يُحدد بعد"
    const val rateAbout = "السعر يُستخدم للتقدير فقط. لا يغيّر أي رصيد ولا أي عملية."
    fun rateLabel(cur: String, base: String) = "1 " + currencyName(cur) + " = ___ " + currencyName(base)
    const val owedToYou = "لك عند العملاء"
    const val youOwe = "عليك للموردين"
    const val recent = "آخر الحركات"
    const val totalCustomerDebt = "إجمالي الدين عند العملاء"
    const val totalSupplierDebt = "إجمالي الدين للموردين"
    const val netLabel = "الصافي"
    const val netLabelMine = "الصافي لك"
    const val netLabelOwed = "الصافي عليك"
    const val thisMonth = "هذا الشهر"
    const val collectedMonth = "دُفِعَ لي هذا الشهر"
    /** The shop's own title over its month block. Unchanged; the personal book calls its block «إحصائيات». */
    const val homeMonthTitle = "ملخص هذا الشهر"
    const val purchasesMonth = "مشتريات من الموردين"
    const val customersWithDebt = "عملاء عليهم دين"
    const val suppliersWithDebt = "موردون لهم دين"
    const val weekTitle = "آخر 7 أيام"
    const val weekCollected = "دفع لي"
    const val weekNewDebt = "دين جديد"
    const val weekEmpty = "لا حركات في آخر 7 أيام"
    const val backupOk = "آخر نسخة احتياطية"
    const val backupNever = "لم تحفظ نسخة احتياطية بعد"
    const val backupStale = "نسخة قديمة، احفظ نسخة جديدة"
    const val backupAction = "احفظ نسخة"
    const val allSettled = "لا ديون مفتوحة"
    const val newTx = "+ عملية جديدة"
    const val whoWith = "مع من تتعامل؟"
    const val kindCustomer = "عميل"
    const val kindCustomerHint = "يشتري مني"
    const val kindSupplier = "مورد"
    const val kindSupplierHint = "أشتري منه"
    const val whatHappened = "ماذا حدث؟"
    const val actDebtHint = "أخذ بضاعة بالأجل"
    const val actPaymentHint = "سدد لي مبلغًا"
    const val actSupDebtHint = "اشتريت منه بالأجل"
    const val actSupPaymentHint = "سددت له مبلغًا"
    const val changeKind = "تغيير"
    const val pickPerson = "اكتب الاسم أو جزءًا من الرقم"
    const val suggestions = "اقتراحات"
    const val addNewCustomerNamed = "إضافة عميل جديد باسم"
    const val addNewSupplierNamed = "إضافة مورد جديد باسم"
    const val addNewByPhone = "إضافة بهذا الرقم"
    // Dormant: no screen shows these any more. Every currency is free (owner, 11 Dec 2026), so the pro prompt they worded
    // was removed; they stay for the 300-entry model, which brings a limit back with its own wording to settle.
    const val proTitle = "عملة إضافية تحتاج تفعيل النسخة"
    const val proText = "هذه النسخة تعمل بعملة بلدك، ومع أي عملة استخدمتها من قبل. لإضافة عملة جديدة يلزم تفعيل النسخة من شاشة حالة النسخة."
    const val ok = "حسنًا"
    const val agingTitle = "عمر الديون عند العملاء"
    const val agingNote = "كم مضى على الديون التي لم تُسدَّد بعد"
    const val age0 = "أقل من شهر"
    const val age1 = "من شهر إلى شهرين"
    const val age2 = "من شهرين إلى 3 أشهر"
    const val age3 = "أكثر من 3 أشهر"
    const val ageDays0 = "0 – 30 يومًا"


    // MARKED FOR HAMEED'S WORDING (composed by the audit, 14 Dec 2026): money whose stored date cannot be read. It is not young and not late,
    // so it gets its own row rather than being counted as a debt entered today, and the note says which field to correct.
    const val agingUnknownDate = "تاريخ غير مقروء"

    // MARKED FOR HAMEED'S WORDING (composed by the audit, 14 Dec 2026): the card's total is a conversion of the sums, the rows are each converted
    // on their own, so adding the rows by hand can give a slightly different number. It says so once, without suggesting the total is wrong: the
    // converted total is the figure the owner chose.
    const val cashConvertedTotalNote = "هذا الإجمالي محوَّل إلى عملة العرض: يُحوَّل مرة واحدة، وكل صف يُحوَّل وحده، فقد يختلف عن جمع الصفوف."
    const val agingUnknownDateNote = "مبالغ لم يُقرأ تاريخها، وهي محسوبة في الإجمالي. صحّح تاريخ الحركة لتدخل في عمرها الصحيح."
    const val ageDays1 = "31 – 60 يومًا"
    const val ageDays2 = "61 – 90 يومًا"
    const val ageDays3 = "+90 يومًا"
    const val agingRecentLabel = "ديون حديثة (أقل من شهرين)"
    /**
     * An AGE bucket, so it says age: it counted debts older than two months and called them late, which is a different claim. What is
     * late is decided by CollectionRule, on the due date when there is one. Composed by the agent, for Hameed to reword.
     */
    const val agingLateLabel = "ديون أقدم من شهرين"
    const val agingNoLate = "لا يوجد تأخير"
    const val agingColPeriod = "المدة"
    const val agingColCustomers = "العملاء"
    const val agingColAmount = "المبلغ"
    const val agingTotal = "الإجمالي"
    /** The total line on the two debt lists: the same word the aging screen already uses for its total row. */
    const val debtTabTotal = "الإجمالي"
    const val agingHint = "اضغط على أي صف لعرض أسماء العملاء في هذه المدة"
    const val dayLetters = "نثرخجسح"
    const val emptyHome = "لا توجد حركات بعد. أضف أول عميل وابدأ."
    const val addFirstCustomer = "أضف أول عميل"
    const val search = "بحث بالاسم أو الرقم"
    const val newCustomer = "+ عميل جديد"
    const val newSupplier = "+ مورد جديد"
    const val emptyCustomers = "لا يوجد عملاء بعد"
    const val emptySuppliers = "لا يوجد موردون بعد"

    /**
     * The «دين عليك» view when it has no open payable. Its rows are filtered to open amounts, so an empty view means there is no open payable in
     * this direction - NOT that the shop has no suppliers, which is what «لا يوجد موردون بعد» says and is false for a shop with four settled
     * ones. That sentence stays on the suppliers list, where it is true.
     *
     * The second half names what the list is doing rather than the state of the names: «الأسماء التي لا دين عليكها لا تظهر هنا». An earlier
     * draft said «الأسماء التي سدّدت», which reads as "blocked" as easily as "settled", and on a screen about debts that is the wrong
     * ambiguity. The change is the owner's, 15 Dec 2026.
     */
    const val debtsNoOpenPayable = "لا يوجد دين مفتوح عليك في هذا العرض. الأسماء التي لا دين عليكها لا تظهر هنا."
    const val name = "الاسم"
    const val phone = "رقم الهاتف (اختياري)"
    const val alsoSupplier = "هو مورد أيضًا"
    const val alsoCustomer = "هو عميل أيضًا"
    const val save = "حفظ"
    const val back = "رجوع"
    const val deleteDigit = "مسح رقم" // description of the keypad delete key for TalkBack only; approved
    const val reversal = "إلغاء قيد"
    const val cancelled = "ملغى"
    const val settled = "لا يوجد دين"
    const val amount = "المبلغ"
    const val note = "ملاحظة (اختياري)"
    const val fullAmount = "كامل المبلغ"
    const val chooseParty = "اختر الشخص"
    const val currency = "العملة"
    const val saved = "تم الحفظ"
    const val newBalance = "الرصيد الآن"
    const val undo = "تراجع"
    const val licenseTitle = "حالة النسخة"
    const val planFree = "النسخة المجانية"
    const val planActive = "الرمز مفعّل"
    const val planGrace = "انتهت صلاحية الرمز. الميزات تعمل مؤقتًا."
    const val planExpired = "انتهت صلاحية الرمز. بياناتك كلها باقية"
    const val planInvalid = "تعذر التحقق من الرمز. تأكد أنه رمز هذا الهاتف وأن التاريخ والوقت على هاتفك صحيحان."
    const val until = "حتى"
    const val deviceCode = "رمز هذا الهاتف"
    const val deviceCodeHelp = "رمز التعريف الخاص بهذا الهاتف."
    const val copyCode = "نسخ الرمز"
    const val codeCopied = "تم نسخ الرمز"
    const val tokenField = "رمز التفعيل"
    const val activate = "تفعيل"
    const val activated = "تم التفعيل"
    const val errLimit = "وصلت إلى حد 30 عميلًا في هذه النسخة. يمكنك متابعة التسجيل لعملائك الحاليين."
    // Dormant: the licence screen no longer prints it. "30 customers and your country's currency" stopped being true on
    // 11 Dec 2026, when the owner made every feature free. A replacement line is the owner's wording to choose.
    const val freeNote = "في هذه النسخة: حتى 30 عميلًا وعملة بلدك. بياناتك لا تُحذف أبدًا."
    const val callWord = "اتصال"
    const val statementSaved = "تم حفظ كشف الحساب"
    const val statementFailed = "تعذر حفظ كشف الحساب"

    // MARKED FOR HAMEED'S WORDING (composed by the audit, 14 Dec 2026): what a statement save that did not complete says. Three sentences
    // because the app knows three different things - nothing was written, the file may be incomplete, or it is written with a size that does
    // not match - and a fourth for a save whose size could not be verified. None of them claims an older copy was preserved or lost: the app
    // cannot know either, and saying so would be a guess about the merchant's own file.
    const val statementNotSavedNoFile = "لم يُحفظ كشف الحساب: لم يصل التطبيق إلى ملف يكتب فيه. جرّب مكانًا آخر."
    const val statementNotSavedOpen = "لم يُحفظ كشف الحساب: تعذر فتح الملف المختار للكتابة. جرّب مكانًا آخر."
    fun statementIncomplete(file: String) = "تعذر إكمال كتابة كشف الحساب في «" + file + "»، وقد يكون الملف غير مكتمل. تحقق منه قبل أن تشاركه."
    fun statementSizeMismatch(file: String) = "حُفظ كشف الحساب في «" + file + "»، لكن حجمه لا يطابق ما كُتب. تحقق منه قبل أن تشاركه."
    const val statementSavedUnverified = "حُفظ كشف الحساب، ولم نتمكن من التحقق من حجمه."
    const val statementTheFileYouChose = "الملف الذي اخترته"
    /** Nothing to export: this party has no currency to report at all (no movements), so no statement can be built.
     *  An empty period is not this case: it still produces a file with the opening balance. */
    const val statementEmpty = "لا توجد حركات لتصديرها"
    const val whatsappWord = "واتساب"
    const val statementWord = "كشف حساب"
    const val statementXlsxWord = "كشف (Excel)"
    const val excelNeedsPro = "التصدير إلى Excel غير متاح في هذه النسخة"
    const val reminderSwitch = "تذكير التحصيل"
    const val reminderSwitchNote = "تنبيه يومي الساعة 9 صباحًا بمن تأخر دينه عندك"
    const val statementCsvWord = "كشف (جدول)"
    // Currency and display-currency copy, the owner's own words. Use these exactly; nothing else
    // in the app uses them, and no purchase or Pro wording may be added to these screens while the licensing decision is open.
    const val currenciesTitle = "العملات"
    const val currencyAddTitle = "إضافة عملة"
    const val currencyDefaultMark = "عملة المحل"
    const val currencyDisable = "إيقاف العملة"
    const val currencyInUseRefusal = "لا يمكن إيقاف هذه العملة لأن لها حركات مسجلة."
    // A locked row says why on the row itself. Where two apply the order is display, then default, then country.
    const val currencyLockedDisplay = "لا يمكن إيقاف هذه العملة لأنها عملة العرض."
    const val currencyLockedDefault = "لا يمكن إيقاف هذه العملة لأنها عملة المحل."
    const val currencyLockedCountry = "لا يمكن إيقاف هذه العملة لأنها عملة بلدك."
    const val displayCurrencyTitle = "عملة العرض"
    /**
     * Says what actually happens: an equivalent appears where the merchant typed a rate in the one-currency view for that session, not
     * everywhere and not automatically. Composed by the agent, for Hameed to reword.
     */
    const val displayCurrencyNote = "كل مبلغ يظهر بجانبه ما يعادله بعملة العرض، إذا كنت أدخلت سعر الصرف في ورقة العملة الواحدة. لا يتغيّر أي رصيد ولا أي حركة."
    /** The file could not be READ, which is not the same as a corrupt backup: a revoked permission or a cloud file that would not open. */
    /** The file carries the same row twice. Composed by the agent, for Hameed to reword. */
    // The reviewer's own product copy, supplied as a file at pin 00dd42d7981df1aec3dc57029bdb356480ca132d, used verbatim: not shortened, not
    // merged, punctuation unchanged. Every one says the merchant's entries and data did not change, and the internal one does not blame the copy.
    const val errRestoreDamaged = "الملف تالف أو ناقص. لم تتغيّر حركات دفترك ولا بياناته. استعد نسخة أخرى."
    const val errRestoreInconsistent = "النسخة غير متّسقة: أرقامها أو تواريخها لا تطابق نفسها. لم تتغيّر حركات دفترك ولا بياناته. استعد نسخة أخرى."
    const val errRestoreInternal = "لم تكتمل الاستعادة، ولم يتّضح السبب. لم تتغيّر حركات دفترك ولا بياناته. أعد المحاولة، وإن تكرّرت فأبلغنا."
    /** Group five, reserved for a CONFIRMED disk-full: the reviewer's own sentence, verbatim. */
    const val errRestoreNoSpace = "لا توجد مساحة كافية على الجهاز. لم تتغيّر حركات دفترك ولا بياناته."
    /**
     * The sixth sentence, composed by the agent in the same shape and marked for Hameed's wording: a storage failure whose class is known but whose
     * kind is not - a revoked permission, a cloud file that will not open, a corrupt file. It says the phone could not read or write the copy, does
     * not blame the file, and makes no claim about space.
     */
    const val errRestoreStorage = "لم تكتمل الاستعادة لأن هذا الجهاز تعذّر عليه قراءة النسخة أو كتابتها. لم تتغيّر حركات دفترك ولا بياناته. أعد المحاولة."
    const val errRestoreDuplicateRow = "الملف يحمل الحركة نفسها أكثر من مرة. لم يتغيّر شيء في دفترك. اطلب نسخة جديدة من الجهاز الذي صدّرها."
    const val errRestoreFileUnreadable = "تعذّر فتح الملف المختار. لم يتغيّر شيء. جرّب ملفًا محفوظًا على هذا الجهاز."
    const val rateTooHigh = "السعر أكبر من الحد المسموح"
    /** Shown before a restore of a file written before the rates moved into the book. */
    const val baseTitle = "العملة الأساسية"
    const val baseNote = "تُحسب بها الأرقام التقديرية في الرئيسية"
    const val baseChangeTitle = "تغيير العملة الأساسية؟"
    const val baseChangeMsg = "ستتغير أسعار الصرف المحفوظة حسب العملة الجديدة، والأسعار التي لا يمكن حسابها ستُحذف وتحتاج إلى إدخالها من جديد."
    const val baseChangeConfirm = "تغيير"
    const val baseChangeCancel = "إلغاء"
    const val dateInvalid = "تاريخ غير صحيح، اكتبه هكذا"
    const val dateReversed = "تاريخ البداية بعد تاريخ النهاية"
    /** Period picker field labels (owner-approved: "من" / "إلى"). */
    const val periodFrom = "من"
    const val periodTo = "إلى"
    const val periodFromLabel = "من تاريخ"
    const val periodToLabel = "إلى تاريخ"
    const val chooseDate = "اختر التاريخ"
    const val clearDate = "مسح"
    const val periodAll = "الكل"
    const val periodThisMonth = "هذا الشهر"
    const val periodLast3Months = "آخر 3 أشهر"
    const val periodThisYear = "هذا العام"
    const val periodClearFilter = "مسح الفلتر"
    const val periodShowAll = "عرض الكل"
    const val periodActivePrefix = "الفترة:"
    const val periodStartWord = "البداية"
    const val periodEmptyLog = "لا توجد حركات في هذه الفترة"
    const val statementPeriodHint = "فترة كشف الحساب للتصدير فقط (اتركها فارغة لكامل السجل)"
    const val statementPdfWord = "كشف (PDF)"
    const val statementTxtWord = "ملف نصي (TXT)"
    const val statementFormatsLabel = "تصدير كشف الحساب بصيغة:"
    const val statementCombinedFormatsLabel = "تصدير الكشف الكلي بصيغة:"
    const val statementChooseFormat = "اختر صيغة الكشف:"
    const val statementChooseCombinedFormat = "اختر صيغة الكشف الكلي:"
    const val statementCurrencyLabel = "العملة:"
    const val statementAllCurrencies = "الكل (كشف كلي)"
    const val statementCombinedTitle = "كشف حساب كلي"
    const val shareCombinedWhatsapp = "إرسال الكشف الكلي عبر واتساب"
    const val copyStatementText = "نسخ النص"
    const val statementCopied = "تم نسخ نص كشف الحساب"
    const val contactRemindLabel = "تذكير بالسداد"
    fun downloadSelectedFormat(fmtLabel: String) = "تحميل ($fmtLabel)"
    fun sendSelectedWhatsapp(isAll: Boolean, fmtLabel: String) =
        if (isAll) "إرسال الكشف الكلي عبر واتساب ($fmtLabel)" else "إرسال الكشف عبر واتساب ($fmtLabel)"
    const val allCurrenciesWord = "جميع العملات"
    const val cashbookTitle = "الصندوق والمصروفات"
    const val cashUnreadableTitle = "الصندوق تالف"
    /** After a committed restore whose cashbook could not be applied: the ledger IS restored, only the cashbook copy was not. */
    const val cashRestoredNotApplied = "لم تُطبَّق استعادة الصندوق، ولم يتغيّر الصندوق الحالي. أغلق التطبيق ثم افتحه من جديد لتُعاد المحاولة."
    /** Shown once when the cashbook file was missing and the last saved copy was opened instead. */
    const val cashRecoveredFromCopy = "ملف الصندوق الحالي غير موجود، فتحنا أحدث حالة وجدناها له. قد لا تظهر آخر حركة سجّلتها."
    const val cashRestoredNotAppliedTitle = "لم تُطبَّق استعادة الصندوق"
    const val cashUnavailableTitle = "الصندوق غير متاح الآن"
    const val cashUnavailableAfterRestore = "تمّت استعادة الدفتر بنجاح، لكن تعذّر فتح الصندوق الآن. أغلق التطبيق ثم افتحه من جديد، وسيحاول التطبيق فتحه مرة أخرى."
    /** The export section on a book with no currency at all. */
    const val cashNoCurrencyExport = "لا توجد عملة في هذا الدفتر بعد، فلا يمكن تصدير تقرير الصندوق."
    /** The add-entry screen on a book with no currency at all. */
    const val cashNoCurrency = "لا توجد عملة في هذا الدفتر بعد، فلا يمكن إضافة قيد في الصندوق."
    const val cashUnreadableBody = "ملف الصندوق تالف أو لا يمكن فتحه. لم يتم تغيير أي شيء ولن تُحفظ قيود جديدة حتى تقرر. بياناتك في الدفتر سليمة."
    const val cashRestoreCopy = "استعادة آخر نسخة سليمة"
    const val cashNoCopy = "لا توجد نسخة سليمة محفوظة. استعد من نسخة احتياطية للتطبيق."
    const val cashRestoreFailed = "تمت الاستعادة، لكن تعذّر تطبيق الصندوق من النسخة. افتح الصندوق وأعد المحاولة."
    const val cashHomeUnreadable = "تعذّر قراءة الصندوق"
    const val cashbookSettingTitle = "الصندوق (المدخولات والمصروفات)"
    const val cashbookSettingNote = "متابعة المدخولات والمصروفات مع احتساب دفعات العملاء والموردين تلقائيًا"
    // The mode switch (d). Wording approved by the owner (2026-12-06); the book names above are already his wording.
    const val modeSwitchRefusedRestore = "لا يمكن تبديل الدفتر الآن: هناك استعادة لم تكتمل. أكملها أو ألغِها أولاً."
    /** A switch whose target would not open: the sentence is shown under the switch chip on Home and the current book is untouched. [book] is the target's name. */
    // Two restore outcomes the app used to keep to itself: a staging copy that was thrown away, and a book put back as it was.
    const val restoreAbandonedNotice = "الاستعادة ما تمتش. دفترك زي ما هو. جرّب تاني."
    const val restoreRolledBackNotice = "رجّعنا دفترك للحالة اللي قبل آخر محاولة، لأن المحاولة ما كملتش."
    // Said before the merchant taps restore on a file older than placements: the totals still balance, the placements do not come back.
    const val restoreNoPlacements = "ده ملف قديم. توزيع الدفعات على الديون هيترتب من الأول، وممكن ديون كانت مسددة تظهر مفتوحة."
    // A commit that failed for any reason other than an unfinished swap: the copy was sound, the book was not replaced.
    const val restoreCommitFailed = "النسخة سليمة، بس مقدرناش نستبدل الدفتر. دفترك زي ما هو."
    fun modeSwitchFailed(book: String) = "لم يُفتح " + book + ": تعذّر فتح بياناته أو مفتاحه. الدفتر الحالي كما هو."
    /**
     * The book the app could not show this launch, and the book it will not create in that book's place without a word.
     *
     * Composed in neutral فصحى for the owner to reword; every line names the book, because the fault this closes is a screen
     * that looked exactly like his own book. The cashbook line is what makes a replacement look real: old cash rows survive the
     * ledger, so they are named rather than shown beside an empty book.
     */
    /**
     * COMPOSED BY THE AGENT (22 Dec 2026) for the owner to reword: the cashbook of the book being switched to cannot be read, so no new
     * book is made over it. Names the file and the reason rather than saying «فشل».
     */
    fun modeCashbookUnreadableLine(book: String) = "لم يُفتح كتاب " + book + ": تعذّرت قراءة ملف الصندوق الخاص به، ولم يُنشأ كتاب جديد. أعد المحاولة، وإن تكرّر فاستعد نسخة احتياطية."
    fun modeMissingLine(book: String) = "لم يُفتح " + book + ": ملفه غير موجود على هذا الجهاز. لن تُسجَّل أي حركة في دفتر آخر قبل أن تختاره."
    fun modeUnreadableLine(book: String) = "لم يُفتح " + book + ": ملفه أو مفتاحه غير صالح. لن تُسجَّل أي حركة في دفتر آخر قبل أن تختاره."
    fun modeCashbookLeftBehind(book: String, rows: Int) = "حركات صندوق " + book + " ما زالت على الجهاز (" + rows + ") ولم تُعرض، لأن دفترها غير موجود."
    fun modeOpenOther(book: String) = "افتح " + book
    const val modeCreateGoneTitle = "الدفتر السابق غير موجود"
    fun modeCreateGoneBody(book: String, rows: Int) =
        "دفتر " + book + " كان موجودًا ولم يعد ملفه على هذا الجهاز." +
            (if (rows > 0) " وحركات صندوقه ما زالت هنا (" + rows + ")." else "") +
            " إن تابعت سيُنشأ دفتر فارغ جديد، ولن تُنقل الحركات القديمة إليه. لا يمكن التراجع."
    const val modeCreateGoneConfirm = "أنشئ دفترًا فارغًا"
    const val cashNetTitle = "صافي الصندوق"
    const val cashTotalIncome = "المدخولات"
    const val cashTotalExpense = "المصروفات"
    const val cashIncomesPlural = "مدخولات"
    const val cashExpensesPlural = "مصروفات"
    const val cashIncomeWord = "مدخول"
    /** The cashbook net is a word, never a sign: a surplus, a shortfall, or a zero that says neither. */
    const val cashSurplus = "زيادة"
    const val cashDeficit = "نقص"
    /** A cashbook month whose net is exactly zero, in words: a bare 0 beside "الشهر" reads like a figure that failed to load.
     *  Composed by the agent side, standing in for Hameed's wording. */
    const val cashNetBalanced = "لا فائض ولا عجز هذا الشهر"
    const val cashDaySurplus = "زيادة اليوم"
    const val cashDayDeficit = "نقص اليوم"
    /** The column that names which of the two a net figure is. */
    const val cashNetState = "حالة الصافي"
    const val cashExpenseWord = "مصروف"
    const val cashAddIncomeTitle = "إضافة مدخول"
    const val cashAddExpenseTitle = "إضافة مصروف"
    const val cashSaveIncome = "حفظ المدخول"
    const val cashSaveExpense = "حفظ المصروف"
    /** A second opening balance for the same currency doubles the opening figure and nothing shows it. Warn, do not block. */
    const val cashOpeningAgainTitle = "رصيد افتتاحي"
    const val cashOpeningAgainBody = "يوجد رصيد افتتاحي لهذه العملة بالفعل. المبلغ الذي تضيفه سيزيد الرصيد. هل تريد المتابعة؟"
    const val cashOpeningAgainYes = "متابعة"
    const val cashOpeningAgainNo = "رجوع"
    const val cashOpenFull = "عرض سجل الصندوق الكامل"
    const val cashAutoSyncBadge = "شامل دفعات العملاء والموردين تلقائيًا"
    const val cashTopExpenses = "أبرز المصروفات"
    const val cashBreakdownTitle = "توزيع التصنيفات"
    const val cashLogTitle = "سجل حركة الصندوق"
    const val cashEmptyPeriod = "لا توجد حركات مالية في هذه الفترة"
    const val cashCategoryLabel = "التصنيف"
    const val cashNewCategory = "تصنيف جديد"
    const val cashNewCategoryHint = "مثال: إنترنت، إعلانات..."
    const val cashAddCatBtn = "إضافة"
    const val cashEditCats = "تعديل"
    const val cashDoneCats = "تم"
    const val cashRenameCatHint = "الاسم الجديد للتصنيف"
    const val cashSaveRename = "حفظ"
    const val cashResetCats = "استعادة التصنيفات الافتراضية"
    const val cashLastCatHint = "يجب بقاء تصنيف واحد على الأقل"
    /**
     * Composed by the agent, for Hameed to reword: the form came back with a submit it never saw the end of, and the book
     * cannot say whether it landed. The merchant is asked to look before saving again, rather than the app guessing.
     */
    const val saveUncertain = "لم يتأكد وصول هذه الحركة. راجع الدفتر قبل أن تحفظها مرة أخرى."
    /** Composed by the agent, for Hameed to reword: the category this draft was filed under is no longer in the book. */
    const val cashCatGone = "تصنيف هذه الحركة لم يبقَ في القائمة. اختر تصنيفًا ثم احفظ."
    // PROPOSAL (needs Hameed's approval): shown when a category name is reserved (automatic payment lines or the opening balance).
    const val cashReservedCatHint = "هذا الاسم يستخدمه التطبيق، اختر اسمًا آخر"
    const val cashDeleteTitle = "إلغاء حركة الصندوق؟"
    const val cashbookDeleteAction = "حذف حركة الصندوق"
    const val cashbookCancelAction = "إلغاء حركة الصندوق"
    const val cashbookAddAction = "إضافة حركة الصندوق"
    const val cashDeleteConfirm = "إلغاء الحركة"
    /**
     * The two debt types on the new-transaction chooser, in the owner's own words (11 Dec 2026). «لك دين» is a debt owed
     * to the shop, «عليك دين» one the shop owes. The income and expense choices use [cashIncomeWord] and [cashExpenseWord].
     */
    const val newTxDebtForMe = "لك دين"
    const val newTxDebtOnMe = "عليك دين"
    const val newTxDebtsSection = "الديون والذمم"
    /** The picker's own bottom row, in the owner's words (12 Dec 2026): the debt, and then which way it goes. Both books. */
    const val pickerAddDebt = "إضافة دين"
    // The picker's own row says what the debts tab says. On 12 Dec 2026 he wrote «بدل لي وعلي خليها دين لي ودين علي»; on 15 Dec 2026 he
    // changed both to «دين لك» و«دين عليك».
    // Two surfaces, one concept, one phrasing.
    const val pickerDebtForMe = debtForMeTab
    const val pickerDebtOnMe = debtOnMeTab
    const val newTxCashSection = "الصندوق (كاش)"
    const val sendReceiptWhatsapp = "إرسال إيصال عبر واتساب"
    const val dateToday = "اليوم"
    const val dateYesterday = "أمس"
    const val dateOther = "تاريخ آخر"
    const val entryDateLabel = "تاريخ العملية"

    // ---- due date on a debt (owner-approved label, 13 Dec 2026) ----
    const val dueDateLabel = "تاريخ الاستحقاق"

    // ---- the search destination: the bar label is the owner's own word (07:07), and «طرف» is his too - he used «الأطراف»
    // himself when he asked for one list instead of customers and suppliers ----
    const val searchTab = "بحث"
    /** The heading over the entries a search found, above the people whose name it matched. */
    const val searchRecords = "الحركات"
    /** What the search row in «المزيد» says under its label, in the personal book where the bar has no search tab. */
    const val moreSearchSub = "ابحث في الحركات والأشخاص"
    const val addParty = "إضافة طرف"

    // ---- the two roles as the person form shows them, singular, the words the app's own counted phrases already use ----
    const val customerRole = "عميل"
    const val supplierRole = "مورد"
    const val filterAll = "الكل"
    const val filterHasDebtCust = "عليه دين"
    const val filterHasDebtSup = "له دين"
    /**
     * The party-list chip. It filters on the age of the oldest open debt (Screens, the "overdue" branch), not on a due date, so it is
     * named for the age it filters on. Composed by the agent, for Hameed to reword.
     */
    const val filterOverdue = "قديم"
    /** Composed by the agent, for Hameed to reword: the chip that shows the parties this list has archived. */
    const val filterArchived = "المؤرشفون"
    /** Composed by the agent, for Hameed to reword: the action that brings an archived party back to the lists. */
    const val partyRestore = "استعادة"
    /** Composed by the agent, for Hameed to reword: the line after a party came back. */
    const val partyRestored = "رجعت إلى القوائم"
    const val filterSettled = "مسدّد"
    const val sortRecent = "الأحدث حركة"
    const val sortHighestDebt = "الأعلى دينًا"
    const val sortAlpha = "الأبجدية"
    const val noMatchingParties = "لا توجد نتائج مطابقة للفلتر الحالي"
    /** «بحث» with nothing typed and no role chosen: the list is the whole book, so an empty one is an empty book, not a filter.
     *  This line is mine (the agent's), not the owner's: it is here for his word and Fateh's read before it ships to anyone. */
    const val noPeopleYet = "لا يوجد أشخاص بعد"
    const val cashSearchHint = "بحث في الديون والصندوق: الاسم أو الرقم أو الملاحظة..."
    const val cashExportTitle = "تصدير ومشاركة تقرير الصندوق"
    const val cashExportBtn = "تصدير / مشاركة التقرير"
    const val cashExportShort = "تصدير"
    const val cashTabMovements = "الحركات"
    const val cashTabAnalytics = "التحليل والتصنيفات"
    const val cashAddIncomeAction = "إضافة دخل"
    const val cashAddExpenseAction = "إضافة مصروف"
    const val cashBalanceTitle = "رصيد الصندوق"
    const val cashFlowOverview = "ملخص التدفق النقدي"
    const val cashExpenseDistTitle = "توزيع المصروفات حسب التصنيف"
    const val cashIncomeDistTitle = "توزيع المدخولات حسب المصدر"
    const val cashSurplusLabel = "نسبة الفائض"
    const val cashDeficitLabel = "نسبة العجز"
    const val cashSourceManual = "قيد يدوي"
    const val cashSourceAutoCustomer = "تلقائي · تحصيل عميل"
    const val cashSourceAutoSupplier = "تلقائي · سداد مورد"
    const val cashPeriodWeek = "هذا الأسبوع"
    const val cashPeriodCustom = "فترة مخصصة"
    const val cashFilterKind = "النوع"
    const val cashFilterType = "نوع المعاملة"
    const val cashFilterCategory = "التصنيف"
    const val cashFilterSource = "المصدر"
    const val cashFilterStatus = "الحالة"
    const val cashFilterAmount = "المبلغ الدقيق"
    const val cashFilterAmountInvalid = "اكتب مبلغًا صحيحًا بهذه العملة لتطبيق فلتر المبلغ."
    const val cashFilterClear = "مسح التصفية"
    const val cashStatusActive = "نشطة"
    const val cashStatusCancelled = "ملغاة"
    const val cashSourceAll = "كل المصادر"
    const val cashSourceManualShort = "يدوي"
    const val cashSourceCustomerShort = "تحصيل عميل"
    const val cashSourceSupplierShort = "سداد مورد"
    /**
     * The day close's parts, named separately (Fateh's review, 12 Dec 2026): what the day opened with, what moved, what it closed
     * with. These three labels are MINE, not the owner's words: they are written here for his approval, and no other screen uses them.
     */
    // Not part of the closing screen that was deleted on 20 Dec 2026: these two label real entry sources in the cashbook
    // (CashbookScreens.kt:1896-1897), and the cashbook keeps them.
    const val cashClosingCollections = "تحصيل العملاء"
    const val cashClosingSupplierPayments = "سداد الموردين"
    const val cashClosingSave = "حفظ الإقفال"
    const val cashClosingCorrect = "حفظ تصحيح جديد"
    // ---- Added by Fateh's side, 13 Dec 2026: the period summary that replaces the day close. Every string we add is inside
    // this one block, in this one place, so it can be resolved as a whole when this file is merged. Nothing outside the block
    // was changed by us. The card reuses existing keys instead of repeating them: dateToday («اليوم»), cashPeriodWeek
    // («هذا الأسبوع»), periodThisMonth («هذا الشهر»), cashTotalIncome («المدخولات»), cashTotalExpense («المصروفات») and
    // netLabel («الصافي»). ----
    const val cashPeriodSummaryTitle = "ملخص الفترة"
    const val cashPeriodSummaryYear = "هذه السنة"
    const val cashPeriodSummaryUntilToday = "حتى اليوم"
    const val cashPeriodSummaryEmpty = "لا حركة في هذه الفترة"
    // ---- End of the block added by Fateh's side. ----
    const val ledgerSearchResults = "نتائج دفتر الديون"
    const val ledgerSearchTypeDebt = "دين"
    const val ledgerSearchTypePayment = "دفعة"
    const val cashRatioTitle = "نسبة المدخولات إلى المصروفات"
    const val cashReportTitle = "تقرير الصندوق والمصروفات"
    const val cashCombinedReportTitle = "تقرير الصندوق الكلي"
    const val cashReportCopied = "تم نسخ تقرير الصندوق"
    fun sendCashReportWhatsapp(isAll: Boolean, fmtLabel: String) =
        if (isAll) "إرسال التقرير الكلي عبر واتساب ($fmtLabel)" else "إرسال التقرير عبر واتساب ($fmtLabel)"
    fun receiptWhatsappText(
        shopName: String,
        partyName: String,
        txWord: String,
        amountText: String,
        dateIso: String,
        ref: String,
        note: String?,
        remainingLabel: String,
        balanceText: String,
    ): String = buildString {
        appendLine("إيصال قيد — $shopName")
        appendLine("الاسم: $partyName")
        appendLine("العملية: $txWord")
        appendLine("المبلغ: $amountText")
        appendLine("التاريخ: $dateIso")
        if (ref.isNotBlank()) appendLine("المرجع: $ref")
        if (!note.isNullOrBlank()) appendLine("ملاحظة: $note")
        append("$remainingLabel: $balanceText")
    }
    const val noWhatsapp = "لا يوجد تطبيق واتساب على هذا الهاتف"
    const val noPhone = "لا يوجد رقم هاتف لهذا الشخص"
    const val undoLeft = "تراجع"
    const val done = "تم"
    const val cancelEntry = "إلغاء القيد"
    const val cancelExplain = "لا يُحذف القيد. يُسجَّل قيد إلغاء، ويبقى القيد القديم ظاهرًا في السجل."
    const val comingSoon = "قريبًا"
    const val notDone = "هذا القسم لم يُبنَ بعد"
    /** A typed party name over the limit: refused, not cut. The wording is the developer's, final. [max] is ShopName.PARTY_MAX (120). */
    fun errPartyNameTooLong(max: Int) = "تعذّر الحفظ، فالاسم يتجاوز الحد المسموح ($max حرفًا). البيانات كما هي."
    /** Shown under the reminder switch when the last attempt to schedule the reminders failed. */
    const val reminderScheduleFailed = "تعذّر جدولة التذكيرات، وسيُعاد المحاولة عند الفتح التالي."

    // MARKED FOR HAMEED'S WORDING (composed by the audit, 14 Dec 2026): reminders are on, but Android will not show them. Two sentences
    // because the fix is in two different places - the app's own notifications, or this app's collection channel - and telling the merchant
    // "notifications are off" when only the channel is muted sends him to the wrong switch.
    const val reminderBlockedApp = "الإشعارات مغلقة لهذا التطبيق، فلن يظهر تذكير التحصيل. شغّلها من إعدادات إشعارات التطبيق."
    const val reminderBlockedChannel = "إشعارات التحصيل مكتومة لهذا التطبيق، فلن يظهر التذكير. أعد تشغيلها من إعدادات إشعارات التطبيق." 
    const val errGeneric = "تعذّر الحفظ. بياناتك كما هي. حاول مرة أخرى."
    // Composed by the agent (19 Dec 2026) and reported to him for rewording: the budgets file exists and could not be opened, so the
    // screen says that instead of drawing an empty book over it. Nothing is written while it is shown.
    const val budgetsUnreadable = "تعذرت قراءة الميزانيات. الملف موجود لكن لم نتمكن من فتحه، ولم يتغير شيء فيه. الإضافة متوقفة حتى تتم قراءة الملف. يمكنك استرجاع نسخة احتياطية من شاشة النسخ الاحتياطي، والاسترجاع يستبدل ملف الميزانيات."
    // Composed by the agent (19 Dec 2026), reported for rewording. A delete is not an addition, so it gets its own clause.
    const val budgetsUnreadableDelete = "لم يُحذف شيء: تعذرت قراءة الميزانيات، ولم يُكتب شيء."
    // Composed by the agent (19 Dec 2026), reported for rewording: a save is not a delete, so it gets its own clause, and it says which
    // failure it was so he is not told to retry something that will keep failing.
    const val budgetsUnreadableSave = "لم تُحفظ الميزانية. تعذرت قراءة الملف، ولم يُكتب شيء."
    // Composed by the agent (19 Dec 2026), reported for rewording: the read worked and the write did not, which is a different thing to
    // tell him than a file he cannot read.
    const val budgetDeleteFailed = "لم يُحذف شيء. بياناتك كما هي. حاول مرة أخرى."
    // Composed by the agent (19 Dec 2026), reported for rewording. A rename is not an addition, so the clause fits what was refused.
    const val budgetsUnreadableRename = "لم يتغير الاسم: تعذرت قراءة الميزانيات، ولم يُكتب شيء."
    // Composed by the agent (19 Dec 2026), reported for rewording: the rename failed, the cashbox went back, and putting the budgets back
    // failed too, so the two are out of step and he has to see it rather than be told the rename failed cleanly.
    const val renameRollbackFailed = "فشلت إعادة التسمية، وتعذر إرجاع الميزانيات. راجع أسماء البنود في الصندوق والميزانية."
    /** Composed by the agent, for Hameed to reword: the cashbook movement was NOT deleted, because its log row could not be written. */
    const val errCashLogNotWritten = "لم يُحذف شيء: تعذّر تسجيل الحركة في سجل التعديلات. حاول مرة أخرى."
    const val errAmount = "اكتب مبلغًا أكبر من صفر"
    /**
     * A paste or fill the field could not read in this currency, refused whole so nothing the merchant did not type lands.
     * It is true for both reasons a paste is refused (the decimals and the grouping), says nothing about zero, and is
     * neutral. Composed by the agent as a stand-in, for Hameed to replace with his own wording.
     */
    const val errPasteCurrency = "هذا الرقم لا يناسب هذه العملة"
    /**
     * COMPOSED BY THE AGENT (22 Dec 2026) for the owner to reword: the amount field's refusals, one sentence per cause. One
     * sentence for a long fraction, a typed comma, a letter and a dot in a zero-decimal currency told him nothing about what to do.
     */
    fun amountFractionLimit(places: Int) = "هذه العملة تقبل " + places + " منزلة عشرية فقط."
    const val amountNoDecimals = "هذه العملة لا تقبل كسورًا."
    const val amountSeparator = "الفاصلة تفصل الآلاف فقط، ولا تُكتب بعد الفاصلة العشرية."
    const val amountNotMoney = "اكتب الأرقام فقط، دون حروف أو مسافات."
    const val errTooBig = "المبلغ كبير جدًا"
    const val errAlreadyCancelled = "هذا القيد ملغى من قبل"
    // The refusal names both ways out, because a debt held by a payment cannot be cancelled until that payment is gone: the
    // payment itself is cancelled, or its placement is voided on the allocation screen. The screen's own title is quoted so
    // the merchant is sent to a place he can find; the phrase is the one [allocTitle] holds, written here because a const
    // cannot be built from a const declared below it.
    const val errHasPayments = "توجد دفعات مرتبطة بهذا الدين. ألغِ الدفعات المرتبطة أولًا، أو ألغِ توزيعها من «توزيع الدفعة على الديون»."

    // Manual payment allocation: the distribution screen's own words. The remainder note reuses badgeInfoLines[4].
    const val allocTitle = "توزيع الدفعة على الديون"
    const val allocDistributed = "الموزع من الدفعة"
    const val allocRemaining = "الباقي غير موزع"
    const val allocDebtOpen = "الباقي من الدين"
    const val errAllocExceedsPayment = "مجموع التوزيع أكبر من الدفعة"
    const val errAllocExceedsDebt = "المبلغ أكبر من الباقي من الدين"

    // Refusal lines for the ledger's typed errors. They are composed by the agent, for Hameed to reword. Where the merchant
    // can act, the line names the condition and the way out; where he cannot, it does not ask him to try again. Values whose
    // refusals share one way out share one line, so a class of conditions costs one line, not one line per value.
    /** The row the screen was showing is no longer in the book: another screen changed it. */
    const val errGone = "لم يعد هذا في الدفتر، فربما تغيّر من شاشة أخرى. أغلق الشاشة وافتحها من جديد."
    /** The entry's currency was switched off: switching it back on is the way out, or picking another currency. */
    const val errCurrencyOff = "عملة هذه الحركة موقوفة. فعّلها من «العملات» في الإعدادات، أو اختر عملة أخرى."
    /** A reversal cannot itself be reversed: the original is already cancelled. */
    const val errReversalNotReversible = "لا يُلغى قيد إلغاء: القيد الأصلي ملغى بالفعل."
    /** A payment placed on a debt of another account: the name, the side and the currency have to match. */
    const val errAllocMismatch = "الدفعة والدين لا بد أن يكونا لنفس الاسم، وبنفس الجهة والعملة."
    /** The placement was already voided. */
    const val errAllocAlreadyVoided = "هذا التوزيع ملغى من قبل."
    /** Nothing in the wallet to place: a deposit comes first. */
    const val errWalletEmpty = "لا يوجد في المحفظة مبلغ متاح. أودِع في المحفظة أولًا."
    /** The row is not the kind this screen works on, so there is nothing here to do. */
    const val errWrongKind = "هذه الحركة ليست من النوع الذي تتعامل معه هذه الشاشة. لم يتغيّر شيء."
    /** A correction points at another entry on the same account, never at a reversal. */
    const val errCorrectionRule = "التصحيح لا يكون إلا على حركة أخرى لنفس الاسم والجهة والعملة، ولا على قيد إلغاء."
    const val errPartyNeedsRole = "لا بد أن يكون الاسم عميلًا أو موردًا، أو كليهما."
    /** Archiving a name that still shows a balance is refused: the balance is settled first. */
    /**
     * The archive refusal, composed per side and per currency. Composed by the agent, for Hameed to reword. Unused until an archive control
     * exists (see ArchiveRefusalText), and kept beside the generic line it will replace.
     */
    const val archiveCurrencyHidden = "عملة غير معروضة في القوائم"
    const val archiveListSeparator = "، و"
    // In the merchant's own terms, not the code's: he does not think in open and credit, he thinks in what the customer owes him and what he
    // owes the customer. Composed by the agent, for Hameed to reword.
    fun archiveOwes(amount: String, currency: String) = "لا يزال عليه لك " + amount + " " + currencyShort(currency)
    fun archiveOwed(amount: String, currency: String) = "لا يزال له عليك " + amount + " " + currencyShort(currency)
    fun archiveRefused(detail: String) = "لا يمكن حذف الاسم: " + detail + ". سدِّد أولًا ثم احذفه."
    const val errPartyHasBalance = "لا يمكن حذف الاسم وعليه رصيد في عملة واحدة على الأقل. سدِّد الرصيد أولًا ثم احذفه."
    /** The phone could not store the write: the same save fails the same way, so the line asks for space and a restart. */
    const val errStorageSave = "لم يُحفظ شيء: تعذّر على التطبيق حفظ البيانات. أغلق التطبيق وافتحه، وتأكد من وجود مساحة فارغة على الهاتف."

    // MARKED FOR HAMEED'S WORDING (composed by the audit, 14 Dec 2026): the book refused the entry after every check passed. It is not the
    // phone, so it does not tell him to free space or restart; it says the entry itself was refused.
    const val errRefusedByBook = "لم يُحفظ شيء: رفض الدفتر هذه الحركة. راجع البيانات ثم أعد المحاولة."

    /**
     * The merchant's line for a refused ledger write: the one place [LedgerError] becomes words, so the same refusal reads the
     * same on every screen. A new value in the ledger's list fails to compile here until it is given a line.
     */
    fun errLine(e: LedgerError): String = when (e) {
        LedgerError.AmountNotPositive -> errAmount
        LedgerError.AmountTooLarge -> errTooBig
        LedgerError.UnknownEntry, LedgerError.UnknownParty -> errGone
        LedgerError.CurrencyDisabled -> errCurrencyOff
        is LedgerError.CurrencyInUse -> currencyInUseRefusal
        LedgerError.CurrencyIsCountry -> currencyLockedCountry
        LedgerError.CurrencyIsDefault -> currencyLockedDefault
        LedgerError.CurrencyIsDisplay -> currencyLockedDisplay
        LedgerError.CurrencyNeedsPro -> proText
        LedgerError.AlreadyReversed, LedgerError.EntryReversed -> errAlreadyCancelled
        LedgerError.CannotReverseReversal -> errReversalNotReversible
        // Composed by the agent (22 Dec 2026) for Hamed to reword: the cancellation date is refused because it is older than the
        // movement it cancels.
        // Composed by the agent (22 Dec 2026) for Hamed to reword: the party is archived, so the cancellation is refused and the route
        // back is named. Refusing beats reopening a balance on someone no list shows.
        LedgerError.CashbookUnreadable -> currencyNeedsCashRead
        LedgerError.PartyArchived -> "لا يمكن إلغاء عملية لطرف محفوظ: قد يعود عليه رصيد ولا يظهر في أي قائمة. أعد الطرف إلى القوائم من «المحفوظون» ثم ألغِ العملية."
        LedgerError.ReversalBeforeOriginal -> "لا يمكن إلغاء عملية بتاريخ أقدم من تاريخها. اختر تاريخ العملية نفسه أو تاريخًا بعده."
        LedgerError.AllocationExceedsPayment -> errAllocExceedsPayment
        LedgerError.AllocationExceedsDebt -> errAllocExceedsDebt
        LedgerError.AllocationMismatch -> errAllocMismatch
        LedgerError.AllocationAlreadyVoided -> errAllocAlreadyVoided
        LedgerError.DebtHasActiveAllocations -> errHasPayments
        LedgerError.NothingInWallet -> errWalletEmpty
        LedgerError.NotAPayment, LedgerError.NotADebt -> errWrongKind
        LedgerError.InvalidDate -> dateInvalid + " 31/1/2026"
        // Composed by the agent, for Hameed to reword: a movement dated after today is refused at entry by his decision (14 Dec 2026).
        LedgerError.FutureDate -> "لا يمكن تسجيل حركة بتاريخ بعد اليوم. اختر تاريخ اليوم أو تاريخًا سابقًا."
        LedgerError.InvalidCorrection -> errCorrectionRule
        LedgerError.PartyNeedsRole -> errPartyNeedsRole
        LedgerError.PartyNameInvalid, LedgerError.BusinessNameInvalid -> shopNameBad
        LedgerError.PartyNameTooLong -> errPartyNameTooLong(ShopName.PARTY_MAX)
        LedgerError.PartyNameDuplicate -> "هذا الاسم لطرف آخر. اختر اسمًا يميّزه عن غيره."
        LedgerError.FreeLimitReached -> errLimit
        LedgerError.PartyHasBalance -> errPartyHasBalance
        LedgerError.RefusedByBook -> errRefusedByBook
        LedgerError.Storage -> errStorageSave
    }

    const val details = "تفاصيل الحركة"
    const val reference = "الرقم"
    const val date = "التاريخ"
    const val total = "المبلغ"
    const val backupSoon = "النسخ الاحتياطي"

    const val backupTitle = "النسخ الاحتياطي"
    const val lastBackup = "آخر نسخة"
    const val neverBackedUp = "لم تحفظ أي نسخة بعد"
    const val backupNow = "احفظ نسخة الآن"
    const val restoreTitle = "استرجاع من نسخة"
    const val backupIntro = "النسخة ملف مشفر تحفظه أنت في المكان الذي تريد. بياناتك لا تُرسل لأي جهة."
    const val password = "كلمة السر"
    const val passwordAgain = "أعد كتابة كلمة السر"
    const val passwordHint = "8 أحرف على الأقل. بدونها وبدون مفتاح الاسترداد لا يمكن فتح النسخة."
    const val errShortPassword = "كلمة السر أقل من 8 أحرف"
    const val errMismatch = "كلمتا السر غير متطابقتين"
    const val recoveryKeyTitle = "مفتاح الاسترداد"
    const val recoveryKeyExplain = "اكتبه على ورقة واحتفظ بها بعيدًا عن الهاتف. إذا نسيت كلمة السر فهذا المفتاح هو الطريق الوحيد لفتح نسختك. لن يظهر مرة أخرى."
    const val keySaved = "كتبت المفتاح وحفظته"
    const val chooseLocation = "اختر مكان الحفظ"
    const val working = "جارٍ العمل… لا تغلق التطبيق"
    const val backupDone = "تم حفظ النسخة"
    const val verifiedBadge = "تم التحقق: الملف سليم ويمكن فتحه"
    const val notVerified = "تم الحفظ لكن لم نتمكن من التحقق من الملف. احفظ نسخة جديدة."
    // COMPOSED BY THE AGENT (20 Dec 2026) for the owner to reword: Home's one line when a file this book owns could not be read
    // at launch. It names the restore route because that is the way back, and it does not claim the data is lost.
    const val homeStartupReadBudgets = "تعذّرت قراءة ملف الميزانيات ولم يتغيّر. إذا كانت لديك نسخة، يمكنك استعادتها من «النسخ الاحتياطي»."
    /**
     * COMPOSED BY THE AGENT (22 Dec 2026) for the owner to reword: a write the app refused, said on Home after the fact. Not the
     * read notice above: a refused write and an unreadable file are different faults, and this one names the operation that failed.
     */
    fun homeWriteRefused(kind: String) = "تعذّر حفظ آخر تعديل (" + kind + ") فلم يُكتب في الملف. جرّب مرة أخرى، وإن تكرّر فصدّر نسخة احتياطية وتأكد من مساحة التخزين."
    const val backupFailed = "لم يتم حفظ النسخة. بياناتك كما هي."
    /**
     * THE OWNER'S WORDING, given through main on 22 Dec 2026 and still his to reword: the one line a backup shows when it carried the
     * ledger and the cashbook but left the budgets out, because the budgets file is there and will not open. It names the missing part
     * rather than only saying the backup worked, and it does not claim the budgets are lost.
     */
    const val backupWithoutBudgets = "نُسخت البيانات بلا الميزانيات: ملفها غير مقروء."
    const val chooseFile = "اختر ملف النسخة"
    const val restoreIntro = "اختر ملف النسخة ثم اكتب كلمة السر أو مفتاح الاسترداد."
    const val useRecovery = "استخدم مفتاح الاسترداد"
    const val usePassword = "استخدم كلمة السر"
    const val restoreNow = "استرجاع"
    const val errWrongSecret = "كلمة السر أو مفتاح الاسترداد غير صحيح"
    const val errNoSpace = "لا توجد مساحة كافية على الجهاز" // disk full while staging a restore; approved
    const val errCorrupt = "الملف تالف أو ناقص. لم يتغير شيء."
    const val errNewer = "هذه النسخة من إصدار أحدث من التطبيق. حدّث التطبيق أولًا."
    const val errCashbookStillWaiting = "دفتر الصندوق من استعادة سابقة ما زال بانتظار أن يُفتح. أغلق التطبيق ثم افتحه من جديد، ثم أعد المحاولة. لم يتغيّر شيء."
    const val restoreWaitingTitle = "صندوق من استعادة سابقة لم يُطبَّق بعد"
    const val restoreWaitingBody = "لم يُطبَّق بعد دفتر الصندوق من الاستعادة السابقة. إذا تابعتَ فسيُحذف نهائيًا. وإذا لم تحتوِ النسخة التي تستعيدها الآن على صندوق، أو ألغيتَ هذه الاستعادة بعد ذلك، فسيبقى الدفتر دون صندوق حتى تستعيد نسخة تحتوي عليه. ملف النسخة الاحتياطية يبقى عندك لتستعيده مرة أخرى."
    const val restoreWaitingContinue = "متابعة وحذف الصندوق المنتظر"
    const val restoreWaitingCancel = "إلغاء"
    const val errCheckFailed = "النسخة لم تجتز الفحص. لم يتغير شيء."
    /**
     * Composed by the agent, for Hameed to reword: a backup file cancels a row that still carries a placement in the same
     * file. Nothing is applied; the file is inconsistent and the book is untouched.
     */
    const val errRestoreReversalNeedsVoid = "الملف يلغي حركة ما زال عليها توزيع قائم فيه. لم يتغيّر شيء في دفترك."
    /**
     * Composed by the agent, for Hameed to reword: the file cancels the same movement twice. Nothing is applied; the app itself cannot
     * write such a file, so it came from another program or a hand-edited copy.
     */
    const val errRestoreDoubleReversal = "الملف يلغي الحركة نفسها مرتين. لم يتغيّر شيء في دفترك."
    // A restore refused because the file belongs to the other book, or because this book has no key. Wording approved by the owner on 2026-12-06.
    fun errWrongModeBook(book: String) = "هذه النسخة تخص " + book + "، وليست هذا الدفتر. لم يتغير شيء."
    /** What to do about it: the file is fine and belongs to the other book, so the way to restore it is to go there. */
    fun errWrongModeAdvice(book: String) = "النسخة دي لـ" + book + ". حوّل لـ" + book + " واستعيدها من هناك."
    const val errRestoreNoKey = "هذا الدفتر لا يملك مفتاحًا صالحًا الآن، فالاستعادة لا تستطيع فتحه. من شاشة المفتاح: استعد من نسخة احتياطية أو ابدأ من جديد. لم يتغير شيء."
    const val errRestoreBookCreated = "لم تكتمل الاستعادة، لكن الدفتر الشخصي أصبح موجودًا على هذا الهاتف. يمكنك إعادة المحاولة من الإعدادات، الاستعادة، وستُرجع النسخة فيه."
    // A restore that is IN PLACE and only failed its last step. Wording approved by the owner on 2026-12-06.
    const val restoreFinishedCloseReopen = "تمت الاستعادة، وبقيت خطوة أخيرة لم تكتمل. أغلق التطبيق وافتحه مرة أخرى لتكتمل."
    const val restoreSummary = "وجدنا في النسخة"
    const val entriesWord = "حركة"
    const val partiesWord = "شخص"
    /** Arabic number agreement (1, 2, 3 to 10, 11 and up). Numbers stay in Western digits, isolated left-to-right like isolate() in ui/Format.kt. */
    internal fun counted(n: Long, one: String, two: String, few: String, many: String, zero: String? = null) =
        if (n == 0L && zero != null) zero else if (n == 1L) one else if (n == 2L) two else if (n in 3L..10L) "\u2066$n\u2069 $few" else "\u2066$n\u2069 $many"
    fun entriesCount(n: Long) = counted(n, "حركة واحدة", "حركتان", "حركات", "حركة")
    fun partiesCount(n: Long) = counted(n, "شخص واحد", "شخصان", "أشخاص", "شخصًا")
    fun suppliersWithDebtCount(n: Long) = counted(n, "مورد واحد له دين", "موردان لهما دين", "موردين لهم دين", "موردًا لهم دين", zero = "لا يوجد موردون لهم دين")
    fun customersWithDebtCount(n: Long) = counted(n, "عميل واحد عليه دين", "عميلان عليهما دين", "عملاء عليهم دين", "عميلًا عليهم دين", zero = "لا يوجد عملاء عليهم دين")
    fun currenciesCount(n: Long) = counted(n, "عملة واحدة", "عملتان", "عملات", "عملة")
    fun secondsCount(n: Long) = counted(n, "ثانية واحدة", "ثانيتان", "ثوانٍ", "ثانية")
    const val replaceWarning = "سيحلّ محلّ البيانات الحالية على هذا الهاتف."
    const val replaceNow = "استبدل البيانات"
    const val restoredDone = "تم الاسترجاع"
    const val restoreHasCashbook = "تحتوي هذه النسخة على الصندوق، وسيُستبدل الصندوق الحالي."
    const val restoreNoCashbook = "لا تحتوي هذه النسخة على الصندوق، وسيُترك الصندوق الحالي كما هو."
    // Composed by the agent (19 Dec 2026), reported for rewording. The confirmation is where he decides, so the budgets file is named
    // here and not only on a banner afterwards: a restore replaces it, and a backup with no budgets clears it.
    const val restoreHasBudgets = "هذه النسخة تحتوي على الميزانيات، وسيُستبدل ملف الميزانيات الحالي."
    const val restoreNoBudgets = "هذه النسخة لا تحتوي على الميزانيات، وسيُحذف ملف الميزانيات الحالي، فلن تبقى ميزانياتك."
    // His words (19 Dec 2026): the destructive choice on the button itself, for a backup that carries no budgets.
    const val restoreAndDeleteBudgets = "استعادة وحذف الميزانيات"
    const val restoredCashNotApplied = "تمت الاستعادة، لكن الصندوق لم يُطبَّق."
    const val cashPendingUnreadable = "تعذّر فتح نسخة الصندوق على هذا الجهاز، ولن تُعاد المحاولة تلقائيًا."
    const val backupKeptUnread = "تعذّرت قراءة الملف الموجود، ولم يُغيَّر شيء. اختر اسمًا آخر."
    const val backupWriteBackFailed = "تعذّرت الكتابة، وقد يكون الملف تالفًا الآن. لا تعتمد عليه."
    const val boxExportFailed = "تعذّر تجهيز ملف اليوم. لم يُرسل شيء."
    const val unsavedTitle = "لم يتم الحفظ"
    const val unsavedBody = "لديك تغييرات غير محفوظة. هل تريد الخروج بدون حفظ؟"
    const val leaveUnsaved = "خروج بدون حفظ"
    const val keepEditing = "متابعة التحرير"
    const val cashFileKept = "ملف الصندوق محفوظ ولم يُحذف."
    const val security = "الأمان"
    // About screen: wording approved by the owner's standing authority.
    // NEW (key recovery, pending approval): wording is a draft until the owner approves it.
    const val keyProblemTitle = "تعذر فتح بياناتك"
    const val keyProblemBody = "المفتاح الذي يفتح قاعدة البيانات في هذا الهاتف غير صالح أو مفقود. البيانات مشفرة ولا يمكن قراءتها بدونه. إن كانت لديك نسخة احتياطية يمكنك الاسترجاع منها بكلمة المرور أو مفتاح الاسترداد."
    const val keyProblemTemp = "قد تكون مشكلة مؤقتة في الهاتف. جرّب مرة أخرى."
    // PROVISIONAL WORDING (unfinished restore): a draft until the owner approves it. Says what is true: the book could not be finished
    // opening, nothing was changed or deleted, and reopening (or the retry) tries the same completion again.
    const val keyUnfinishedTitle = "لم يكتمل فتح بياناتك"
    const val keyUnfinishedBody = "بدأ فتح بياناتك ولم يكتمل. لم يتغيّر شيء ولم يُحذف شيء. إعادة المحاولة أو إعادة فتح التطبيق تحاول مرة أخرى."
    const val keyRetry = "حاول مرة أخرى"
    const val keyRestore = "الاسترجاع من نسخة احتياطية"
    const val keyStartOver = "ابدأ من جديد"
    const val keyStartOverWarn = "سيبدأ التطبيق بدفتر فارغ. لن تظهر بياناتك الحالية، لكنها تبقى محفوظة في ملفات جانبية على الهاتف ولا تُحذف، ولا يمكن قراءتها بدون المفتاح."
    const val keyStartOverType = "اكتب كلمة «ابدأ» للتأكيد"
    const val keyStartOverWord = "ابدأ"
    const val keyStartOverConfirm = "ابدأ بدفتر فارغ"
    const val keyActionFailed = "تعذر تنفيذ ذلك. لم يتغير شيء."
    const val errDbOpen = "تعذر فتح قاعدة البيانات. بياناتك لم تتغير."
    const val aboutTitle = "حول التطبيق"
    const val versionLabel = "الإصدار"
    const val aboutTagline = "قيّد لإدارة الحسابات والديون"
    // Support and privacy contact (owner gave the numbers and email; wording approved by the owner). Callers pass the values already LTR-isolated.
    fun supportLine(wa1: String, wa2: String, mail: String) = "للدعم والخصوصية: واتساب $wa1 أو $wa2، البريد $mail"
    const val settings = "الإعدادات"

    const val lockTitle = "أدخل الرمز"
    const val pinWrong = "الرمز غير صحيح"
    const val pinTriesLeft = "محاولات متبقية"
    const val pinWait = "انتظر قبل المحاولة مرة أخرى"
    const val pinSeconds = "ثانية"
    const val pinOn = "قفل التطبيق مفعّل"
    const val pinOff = "قفل التطبيق غير مفعّل"
    const val pinExplain = "الرمز يمنع من يمسك هاتفك وهو مفتوح من رؤية دفترك. لا يحمي إذا كان الهاتف نفسه مخترقًا. 6 أرقام أكثر أمانًا من 4."
    const val pinEnable = "تفعيل الرمز"
    const val pinSix = "6 أرقام (موصى به)"
    const val pinFour = "4 أرقام"
    const val pinNew = "اكتب رمزًا جديدًا"
    const val pinConfirm = "أعد كتابة الرمز"
    const val pinMismatch = "الرمزان غير متطابقين. ابدأ من جديد."
    const val pinOld = "اكتب الرمز الحالي"
    const val pinChange = "تغيير الرمز"
    const val pinDisable = "إيقاف الرمز"
    const val pinSaved = "تم تفعيل الرمز"
    // The way back from a forgotten PIN: the phone's own credential confirms it and the PIN is cleared, the book untouched.
    const val pinForgot = "نسيت الرقم؟"
    const val pinResetNoDeviceLock = "محتاج قفل للجهاز علشان تقدر تستعيد الرقم"
    const val autoLock = "القفل التلقائي"
    const val lockNow = "فورًا"
    const val lockMinute = "بعد دقيقة"
    const val lockFive = "بعد 5 دقائق"
    const val hideRecents = "إخفاء التطبيق من لقطات الشاشة والتطبيقات الأخيرة"
    const val hideRecentsOff = "تنبيه: عند الإيقاف قد تظهر بياناتك في لقطات الشاشة وقائمة التطبيقات الأخيرة."
    // Fingerprint unlock. Wording approved by Hameed. Replaces biometricSoon.
    const val biometricTitle = "فتح التطبيق بالبصمة"
    const val biometricNote = "افتح التطبيق بالبصمة بدل كتابة الرمز. الرمز يبقى متاحًا دائمًا. أي بصمة مسجلة في الهاتف ستفتح التطبيق."
    const val biometricNone = "لا توجد بصمة مسجلة في الهاتف. أضف بصمة من إعدادات الهاتف أولًا."
    const val biometricUnsupported = "البصمة غير متاحة على هذا الهاتف."
    const val biometricNeedPin = "فعّل الرمز أولًا لاستخدام البصمة."
    const val biometricPrompt = "افتح التطبيق بالبصمة"
    const val biometricUsePin = "استخدم الرمز"
    const val biometricUse = "استخدم البصمة"
    const val biometricLocked = "البصمة موقوفة مؤقتًا. استخدم الرمز."
    const val biometricError = "تعذرت قراءة البصمة. استخدم الرمز."
    const val shop = "المحل"
    const val countryChange = "تغيير الدولة"
    const val countryWarn = "الدولة تحدد عملة المحل. يُسجَّل التغيير في سجل المراجعة ولا يغيّر حركاتك السابقة."
    const val appearance = "المظهر"
    const val themeSystem = "حسب الهاتف"
    const val themeLight = "فاتح"
    const val themeDark = "داكن"
    const val languageRow = "اللغة: العربية"
    const val privacyTitle = "الخصوصية"
    const val privacyText = "بياناتك على هذا الهاتف فقط ومشفرة. حاليًا لا يغادر الهاتف أي شيء. النسخ الاحتياطي ملف تحفظه أنت."

    // Wording chosen by the owner, mirrored for the supplier side in the same style.
    fun debtWord(customer: Boolean) = if (customer) "دين عنده" else "دين له عندي"
    fun paymentWord(customer: Boolean) = if (customer) "دفع لي" else "ما دفعته له"
    fun remainingWord(customer: Boolean) = if (customer) "باقي الدين عنده" else "الدين باقي له عندي"

    /** The header of a customer's balance card when the balance stands in the customer's favour. One constant, one edit. */
    const val remainingCustomerCredit = "باقي رصيده"

    /**
     * The supplier's two headers, a matched pair in the owner's words (10 Dec): what the shop owes him, and what he holds for
     * the shop. They replace «الدين باقي له عندي», which stated one direction on a card that can stand either way.
     *
     * They ARE the statement's two closing words, not a second copy of them: the card and the statement under the same
     * account read one vocabulary, so a change here reaches both or neither. The strings live in Unsigned because the
     * writers ask that object, and naming them twice is how two surfaces drift apart.
     */
    const val supplierDebtHeader = app.qayyid.export.Unsigned.SUPPLIER_OWED
    const val supplierCreditHeader = app.qayyid.export.Unsigned.SUPPLIER_CREDIT

    /**
     * The same header for a card whose balance can stand either way. The direction lives here now that the rows under it carry
     * only the amount and its currency, so the header has to say which way the balance stands. A supplier's card flips too:
     * «دين للمورد» when the shop owes him, «رصيد المورد» when he holds a surplus. A customer at exactly zero keeps the debt
     * header over a bare figure, which the owner confirmed.
     */
    fun remainingWord(customer: Boolean, netMinor: Long) = when {
        !customer -> if (netMinor < 0L) supplierCreditHeader else supplierDebtHeader
        netMinor < 0L -> remainingCustomerCredit
        else -> remainingWord(true)
    }

    val countries = listOf(
        Triple("YE", "اليمن", "YER"), Triple("EG", "مصر", "EGP"),
        Triple("SA", "السعودية", "SAR"), Triple("AE", "الإمارات", "AED"),
    )
    /**
     * The narrow form for a card, and the full Arabic name. Both come from the currency table
     * ([app.qayyid.domain.Currencies]), which is the one place a code gains a name: a currency added there is named on
     * every screen, statement and export at once, and a code the table does not know shows as its own ISO code rather
     * than as a guess.
     */
    fun currencyShort(code: String) = app.qayyid.domain.Currencies.short(code)
    fun currencyName(code: String) = app.qayyid.domain.Currencies.nameAr(code)

    // WhatsApp: share a statement file and customer reminder. Wording approved by the owner (via Main); the app only opens WhatsApp, the user presses send.
    const val shareStatementWhatsapp = "إرسال الكشف عبر واتساب"
    /** [number] must already be LTR-isolated by the caller. */
    fun shareHint(name: String, number: String) = "سيُفتح واتساب لتختار المحادثة. أرسل الكشف إلى $name ($number) وتأكد من الاسم والرقم قبل الإرسال."
    const val shareWarnTitle = "سيغادر الملف هاتفك"
    const val shareWarnText = "سيُرسل كشف الحساب إلى هذا الشخص عبر واتساب. بعد الإرسال تصبح نسخة الملف خارج قيّد. واتساب تطبيق مستقل له سياسة خصوصية خاصة به."
    const val reminderWhatsapp = "إرسال تذكير عبر واتساب"
    fun customerReminderText(name: String, amount: String, currency: String) =
        "السلام عليكم $name، تذكير بأن المبلغ المستحق $amount${if (currency.isBlank()) "" else " $currency"}. شكرًا لك."
    fun supplierShareText(name: String) = "السلام عليكم $name، مرفق كشف الحساب بيننا. شكرًا لك."
    fun customerShareText(name: String) = "السلام عليكم $name، مرفق كشف حسابك. شكرًا لك."
    const val noWhatsappShare = "لا يوجد تطبيق واتساب على هذا الهاتف. يمكنك حفظ الكشف وإرساله بطريقة أخرى."
    const val whatsappShareFailed = "تعذر فتح واتساب. حاول مرة أخرى."

    // ============================================================================================
    // PROVISIONAL WORDING - PENDING HAMEED'S APPROVAL. Nothing here is final.
    //
    // Every string below is my proposed Arabic for the next-cycle screens, written by me because the
    // screens cannot be wired without words. Main asked for them in one marked block so that when the
    // owner approves or edits the list, the change is a value change here and nowhere else.
    // NO string outside this block is provisional: everything above it is approved wording.
    // ============================================================================================

    /** The sheet that shows the exact message before WhatsApp opens: the app never sends anything by itself. */
    const val remindConfirmTitle = "رسالة التذكير"
    const val remindConfirmNote = "ستُفتح محادثة واتساب وهذه الرسالة مكتوبة فيها، والإرسال بيدك."
    const val remindConfirmSend = "افتح واتساب"

    // Filter batch
    const val filterOverpaid = "رصيد زائد"
    fun filterNoPaymentSince(days: Int) = "لم يدفع منذ $days يومًا"
    const val filterTxCount = "عدد الحركات"
    const val filterGreater = "أكبر من"
    const val filterLess = "أصغر من"
    const val filterHideZero = "إخفاء الرصيد الصفري"
    const val filterSavePreset = "احفظ هذه التصفية"
    const val filterPresets = "تصفيات محفوظة"
    const val customerEdit = "تعديل بيانات العميل"
    const val customerDelete = "حذف العميل"
    const val customerDeleteWarn = "سيُخفى العميل من القوائم، وتبقى حركاته في الدفتر."
    const val lastPaymentHeader = "آخر دفعة"

    // Scheduled backups (settings surface)
    const val autoBackupTitle = "النسخ التلقائي"
    const val autoBackupToggle = "نسخة احتياطية كل ليلة"
    const val autoBackupPickFolder = "اختر مجلدًا لحفظ النسخ"
    const val autoBackupNoFolder = "لم تختر مجلدًا. النسخ تُحفظ داخل التطبيق فقط."
    fun autoBackupFolder(name: String) = "المجلد: $name"
    const val autoBackupSavedTree = "آخر نسخة تلقائية حُفظت في المجلد."
    const val autoBackupSavedApp = "آخر نسخة تلقائية حُفظت داخل التطبيق، لا في المجلد."
    fun autoBackupSharedFailed(date: String) = "تعذّر الحفظ في المجلد منذ $date. النسخ تُحفظ داخل التطبيق. اختر المجلد مرة أخرى أو أعد منح الإذن."
    /**
     * The line that says the chain stopped, with the number of days since the last success. PLACEHOLDER wording: the
     * owner supplies the final Arabic, and only this line changes when it arrives. Shown only when
     * AutoBackup.backupsStopped says so, which is past two missed nights.
     */
    /**
     * Shown before a restore is confirmed, when the file predates the shared box and this phone has one. What it conveys:
     * the file was made before shared boxes existed, so the box on this phone is not in it, will not come back, and has
     * to be set up again. PROVISIONAL wording: the developer's text with one standard-Arabic change (a standard phrase in place of a dialect one); the developer picks the final, and only this line
     * changes when he does.
     */
    const val restoreNoBox = "هذا الملف أقدم من الصندوق المشترك، فصندوقك غير موجود فيه، ويجب إعداده من جديد"
    fun autoBackupStale(days: Long) = "آخر نسخة ناجحة قبل $days يومًا"
    const val autoBackupKeep = "يُحفظ آخر ٧ نسخ، والأقدم يُحذف."
    const val autoBackupOff = "إيقاف النسخ التلقائي"
    const val autoBackupOffNote = "النسخ المكتوبة تبقى تُفتح بالمفتاح الذي كتبته."
    const val autoBackupAskKey = "هذا المجلد فيه نسخ سابقة. اكتب مفتاح الاسترداد الذي كتبته عند تشغيل النسخ التلقائي."
    const val autoBackupWrongKey = "هذا المفتاح لا يفتح النسخ في هذا المجلد. لم يتغير شيء."
    const val autoBackupUnreadable = "تعذّر قراءة النسخ في هذا المجلد. لم يتغير شيء. جرّب مجلدًا آخر، أو ملفًا أحدث إن كان لديك."
    const val autoBackupLostKey = "فقدت المفتاح القديم، استخدم مفتاحًا جديدًا"
    const val autoBackupLostKeyWarn = "النسخ الموجودة في المجلد تُفتح بالمفتاح القديم فقط. احتفظ بالمفتاحين إن أردت تلك الملفات."

    // Reminder day and time pickers
    /** ISO order: index 0 is Monday (1) .. index 6 is Sunday (7). */
    val reminderWeekdayNames = listOf("الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة", "السبت", "الأحد")
    const val reminderDay = "يوم التذكير"
    const val reminderTime = "وقت التذكير"
    /** The time field shows 12-hour with ص/م, so the message teaches that shape and not a 24-hour one. */
    const val errTime = "اكتب الوقت مثل 9:00 ص أو 3:05 م"
    const val reminderAnyDay = "أي يوم"

    // Edit log screen
    // COMPOSED BY THE AGENT (22 Dec 2026) for the owner to reword: the archived-parties screen and its lines.
    /** COMPOSED BY THE AGENT (22 Dec 2026) for the owner to reword: there are more period chips off the right edge. */
    /** COMPOSED BY THE AGENT (22 Dec 2026) for the owner to reword: these period figures stop at the period's last day. */
    /** COMPOSED BY THE AGENT (22 Dec 2026) for the owner to reword: the Debts figure is a credit AFTER open invoices, and the held amount. */
    /** COMPOSED BY THE AGENT (22 Dec 2026) for the owner to reword: the cashbook cannot be read, so no currency is switched off or on. */
    /** COMPOSED BY THE AGENT (22 Dec 2026) for the owner to reword: a stored opening balance is no longer counted in any figure. */
    const val cashOpeningNoLongerCounted = "رصيد افتتاحي لم يعد يُحتسب: الأرقام تبدأ من أول حركة فعلية."
    const val currencyNeedsCashRead = "تعذّرت قراءة الصندوق، فلا يمكن تغيير العملات الآن: قد تكون هناك حركات نقدية بعملة تريد إيقافها. أعد المحاولة بعد أن يُقرأ الصندوق."
    const val debtsCreditAfterInvoices = "بعد خصم الفواتير المفتوحة"
    const val debtsWalletHeld = "المحفوظ في المحفظة:"
    /** COMPOSED BY THE AGENT (22 Dec 2026) for the owner to reword: a wallet deposit is an advance, not a payment of a bill. */
    const val cashAdvanceWord = "دفعة مقدمة"
    const val budgetAsOfPeriodEnd = "حتى آخر الفترة"
    const val cashPeriodMoreRight = "← مرّر للمزيد من الفترات"
    const val archivedTitle = "المحفوظون"
    const val archivedSub = "طرف محفوظ مع رصيده، وإعادته إلى القوائم"
    const val archivedNone = "لا يوجد طرف محفوظ."
    const val archivedNoBalance = "لا رصيد عليه"
    const val archivedRestore = "إعادة إلى القوائم"
    const val archivedSideCustomer = "عميل محفوظ"
    const val archivedSideSupplier = "مورد محفوظ"
    fun archivedWithMoneyLine(n: Int) = "طرف محفوظ عليه رصيد: " + n + ". اضغط للعرض."
    const val editLogTitle = "سجل التعديلات"
    /** COMPOSED BY THE AGENT (22 Dec 2026) for the owner to reword: the unsent-day count could not be read, so it is unknown, not zero. */
    const val boxUnsentReadFailed = "تعذّرت قراءة الأيام غير المرسلة من هذا الكتاب، فالعدد غير معروف. لم يُرسل شيء ولم يتغيّر شيء."
    /** COMPOSED BY THE AGENT (22 Dec 2026) for the owner to reword: the one-line description under the menu entry for the edit log. */
    const val moreEditLogSub = "كل تعديل وحذف ومن عدّله"
    const val editLogReason = "سبب التعديل"
    const val editLogReasonHint = "اختياري: لماذا عدّلت؟"
    const val editLogBefore = "قبل"
    const val editLogAfter = "بعد"
    const val editLogEmpty = "لا توجد تعديلات بعد."

    // Edit log action labels. Provisional: these are mine, pending the owner's approval, and every one of them is listed on
    // the fix list. An action with no label here shows its own id rather than a guess, so a new one is visible, not hidden.
    const val logPartyReactivate = "إعادة إلى القائمة"
    /** Composed by the agent, for Hameed to reword: a person already in the book was given an extra role. */
    const val logPartyRole = "إضافة دور لشخص موجود"
    const val logEntryCreate = "حركة جديدة"
    const val logEntryNote = "تعديل ملاحظة حركة"
    const val logEntryDate = "تعديل تاريخ حركة"
    const val logAllocationCreate = "توزيع دفعة على الديون"
    const val logAllocationVoid = "إلغاء توزيع"
    const val logWalletCollect = "تحصيل من المحفظة"
    const val logFxRateRemove = "حذف سعر صرف"
    const val logFxBase = "تغيير عملة العرض"
    const val logFxImport = "استيراد أسعار"
    const val logCurrencyEnable = "تشغيل عملة"
    const val logCurrencyDefault = "تغيير عملة المحل"
    const val logBusinessCreate = "إنشاء الدفتر"
    const val logBoxImport = "استيراد ملف الصندوق"
    const val logBackupRestore = "استعادة نسخة"

    // Wallet: the prepaid balance, no screen yet
    const val walletBalance = "الرصيد المقدم"
    const val walletDeposit = "إيداع في المحفظة"
    /** The totals screen's own line for the money the shop is holding for its customers. Never part of what they owe it. */
    const val walletHeldByShop = "أرصدة العملاء عندك"
    /** Composed by the agent, for Hameed to reword: the payables card's mirror of «أرصدة العملاء عندك» - money a supplier is holding for the shop. */
    const val walletHeldBySuppliers = "أرصدة عند الموردين"
    // ---- budgets, in the personal book only ----
    // Composed by the agent, for Hameed to reword. A budget is a heading he sets for a period and measures his own spending against.
    const val budgetsTitle = "الميزانيات"
    const val budgetsSub = "ما تنوي إنفاقه مقابل ما أنفقته"
    const val budgetsHomeEmpty = "اضغط لإضافة أول ميزانية"
    const val budgetsEmpty = "لا توجد ميزانية بعد. أضف ميزانية للطعام أو الإيجار أو التعليم، وحدّد لكل بند مسؤوله."
    const val budgetNew = "ميزانية جديدة"
    const val budgetName = "اسم الميزانية"
    const val budgetFrom = "من تاريخ"
    const val budgetTo = "إلى تاريخ"
    const val budgetPeriodBad = "التاريخ غير صحيح أو النهاية قبل البداية."
    const val budgetLines = "البنود"
    const val budgetCategory = "التصنيف"
    const val budgetAmount = "المبلغ"
    /**
     * Composed by the agent (21 Dec 2026) and reported for rewording: a figure above the ledger's documented cap, with the cap
     * written in his own currency instead of as a number of minor units. Replaces «المبلغ كبير» in the budget amount fields,
     * which named nothing he could act on.
     */
    fun budgetAmountAboveLimit(limit: String) = "أقصى مبلغ يقبله الدفتر هو $limit، وهذا أكبر منه."
    const val budgetResponsible = "المسؤول (اختياري)"
    const val budgetAddLine = "إضافة بند"
    const val budgetEditLine = "تعديل البند"
    const val budgetRemoveLine = "حذف البند"
    const val budgetLineUpdated = "تم تعديل البند"
    const val budgetRemaining = "الباقي"
    const val budgetOver = "تجاوز"
    /**
     * Composed by the agent, for Hameed to reword: the three figures a budget is planned against, in the card's own words.
     *
     * «داخل الصندوق», not «مدخول الفترة»: the figure is every row that came into the cashbook in this period, in this currency, so it holds
     * the customers' collections and an opening balance as well as what he typed as income. Calling it income invites him to read earnings,
     * and a plan measured against a number that is not earnings would warn him about money he does have (Moneef's question, 21 Dec 2026).
     * The period is the card's own date range, printed just above the figure, so the label does not have to carry it and stay one line.
     * The dialect variant, if he prefers his own voice: «اللي دخل الصندوق» / «المتبقي من اللي دخل».
     */
    const val budgetIncomeOfPeriod = "داخل الصندوق"
    const val budgetPlanned = "المخطط"
    const val budgetIncomeLeft = "المتبقي من الداخل"
    /**
     * Composed by the agent, for Hameed to reword: the plan is above what came into the cashbook this period. A warning, not a gate - money
     * is recorded late, so a plan that looks too large today can be right once this week's collections are typed in.
     * The dialect variant, if he prefers his own voice: «المخطط أكبر من اللي دخل الصندوق الفترة دي بـ X. تقدر تحفظ؛ ممكن الداخل ما انسجّلش بعد.»
     */
    fun budgetOverIncome(amount: String) =
        "المخطط يتجاوز ما دخل الصندوق في هذه الفترة بمقدار " + amount + ". الحفظ مسموح، وقد يكون الداخل لم يُسجَّل بعد."
    /**
     * COMPOSED BY THE AGENT (22 Dec 2026) for the owner to reword: the same warning with no figure in it, for the card and the
     * dialog, where the three figures above already carry the signed shortfall. Saying it in the cell and again in the sentence was
     * the same gap twice; the cell keeps the number, so the sentence says it in words.
     */
    const val budgetOverIncomeWords = "المخطط أكبر من الداخل في هذه الفترة. الحفظ مسموح، وقد يكون الداخل لم يُسجَّل بعد."
    const val budgetStateOver = "تجاوزت الميزانية"
    const val budgetStateAhead = "الإنفاق أسرع من الفترة"
    const val budgetStateOnPace = "الإنفاق داخل الفترة"
    const val budgetStateNotStarted = "لم يُنفق شيء بعد"
    /** Composed by the agent (22 Dec 2026) and reported for rewording: the period is over, so the card speaks in the past. */
    const val budgetStateEnded = "انتهت الفترة"
    fun budgetElapsed(permille: Int) = "مضى " + (permille / 10) + "% من الفترة"
    const val budgetDrillEmpty = "لا توجد حركات في هذا البند بعد."
    const val budgetDrillTotal = "المجموع"
    const val budgetDelete = "حذف الميزانية"
    const val budgetEdit = "تعديل الميزانية"
    const val budgetSaved = "تم حفظ الميزانية"
    const val budgetLineAdded = "تمت إضافة البند"
    /**
     * COMPOSED BY THE AGENT (22 Dec 2026) for the owner to reword: what was added, named. He said an add that says only «تمت
     * إضافة البند» does not tell him the line went in (his words, 22 Dec 2026).
     */
    fun budgetLineAddedNamed(category: String, amount: String) = "أُضيف البند: " + category + " · " + amount
    /** The same confirmation when the add replaced the line already in the list instead of appending a new one. */
    const val budgetLineEdited = "تم تعديل البند"
    const val budgetSaveFailed = "لم تُحفظ الميزانية. لم يتغير شيء، وحاول مرة أخرى."
    /** Shown in place of the currency chips once a budget has spending counted against it, so a saved figure cannot be re-pointed. */
    const val budgetCurrencyLocked = "العملة لا تتغير بعد أن يُحسب للميزانية إنفاق. احذف الميزانية وأنشئها بالعملة التي تريد."
    const val budgetEditHint = "عدّل الاسم أو الفترة أو البنود، ثم احفظ."
    /** A cashbook category that entries still point at: refused, and the refusal carries the number. */
    fun cashCategoryInUse(count: Int) = "لا يمكن حذف هذا التصنيف: عليه " + count + " حركة. انقل حركاته أو أعد تسميته أولًا."
    /**
     * COMPOSED BY THE AGENT (22 Dec 2026) for the owner to reword: the same refusal as [cashCategoryInUse], for the budget lines
     * that name the category rather than the cashbook rows. Deleting it would leave the plan pointing at a name the book no longer
     * offers.
     */
    fun cashCategoryInUseByBudget(count: Int) = "لا يمكن حذف هذا التصنيف: عليه " + count + " بندًا في الميزانيات. انقله إلى تصنيف آخر أو أعد تسميته أولًا."
    /** Composed by the agent, for Hameed to reword: the same rule as the delete above, for the reset that drops every custom category at once. */
    fun cashResetRefused(count: Int) = "لا يمكن استعادة التصنيفات الافتراضية: على التصنيفات المخصّصة " + count + " حركة. انقل حركاتها أو أعد تسميتها أولًا."
    // Why the save button is not live yet, in the order the dialog asks for it. A dead button with no reason is what made him think the app
    // was broken (owner, 17 Dec 2026): the line sits under the button and changes as the fields change. Composed by the agent, to be reworded.
    const val budgetNeedName = "اكتب اسم الميزانية أولًا."
    const val budgetNeedPeriod = "راجع تاريخي البداية والنهاية."
    const val budgetNeedLineCategory = "اكتب تصنيف البند أولًا."
    const val budgetNeedLineAmount = "اكتب مبلغًا للبند أولًا."
    const val budgetLineDuplicate = "هذا التصنيف موجود في الميزانية. عدّل بنده بدل إضافة ثانٍ."
    // His own words (19 Dec 2026), given for the By Person view when it has nothing to show: a blank screen reads as broken.
    const val budgetNoLinkedBudgets = "مفيش ميزانيات مربوطة بشخص لسه."
    const val budgetNoneYet = "مفيش ميزانيات لسه."
    // The currency is locked by a line as well as by spending: a line's amount is stored in the budget's own minor units, so switching the
    // currency would rescale it by the ratio of the two currencies' decimals (audit round 2, 17 Dec 2026).
    const val budgetCurrencyLockedLines = "العملة لا تتغير بعد إضافة بند. احذف البنود ثم غيّرها."
    // The same lock, for a typed amount that has not become a line yet: the amount is read against the currency on screen.
    const val budgetCurrencyLockedAmount = "العملة لا تتغير بعد كتابة مبلغ. امسح المبلغ ثم غيّرها."
    // A budget in a currency the cashbook has no rows in this period: nothing could be counted, so it must not say "0 spent, not started".
    const val budgetNoRowsInCurrency = "لا توجد حركات بهذه العملة في هذه الفترة."
    // A line whose category has no rows behind it: the match is exact and the category is free text, so this is also what a typo looks like.
    const val budgetLineNoRows = "لا حركات في هذا التصنيف"
    // Leaving the sheet with unsaved changes, which the entry form next door already asks about.
    /** A restore whose backup carried no budgets: the backup worked, and the old file was cleared because it described a book that is gone. */
    const val budgetsRestoreCleared = "استُعيدت النسخة ولم تكن تحمل ميزانيات، فحُذفت ميزانيات الدفتر السابق لأنها كانت تصف دفترًا لم يعد موجودًا. النسخة نفسها سليمة."

    // COMPOSED BY THE AGENT (20 Dec 2026) for the owner to reword: the budgets file that is there now cannot be read, so a restore
    // leaves it exactly as it is instead of replacing it with the backup's budgets. Said at the confirm step, before the tap.
    const val restoreBudgetsUnreadable = "ميزانياتك الحالية لا يمكن قراءتها، والاسترجاع سيستبدلها بميزانيات هذه النسخة."
    // COMPOSED BY THE AGENT (20 Dec 2026) for the owner to reword: the same refusal, said on the restore's result.
    const val budgetsRestoreRefused = "استُعيدت النسخة، لكن ملف الميزانيات الحالي لا يمكن قراءته فلم يُستبدل وبقي كما هو، وميزانيات النسخة لم تُكتب."
    /**
     * COMPOSED BY THE AGENT (22 Dec 2026) for the owner to reword: a restore whose backup carried NO budgets and whose budgets file could
     * not be read. The file is left alone rather than cleared, and the sentence says which file and why, because the alternative was his
     * only copy of the budgets replaced by nothing while the restore reported success.
     */
    /**
     * COMPOSED BY THE AGENT (22 Dec 2026) for the owner to reword: a restore whose backup carries no budgets over a file that cannot be
     * read. Said on the confirm screen, before the tap, because the restore then leaves that file exactly as it is.
     */
    /**
     * COMPOSED BY THE AGENT (22 Dec 2026) for the owner to reword: the book and the cashbook came back and the backup's budgets did not,
     * over a budgets file that reads fine. The old budgets are still there and no longer describe the restored book.
     */
    const val budgetsRestoreNotWritten = "استُعيدت النسخة، لكن ميزانياتها لم تُكتب فبقي ملف الميزانيات القديم كما هو، وهو يصف الكتاب السابق."
    const val restoreBudgetsKeptUnreadable = "ميزانياتك الحالية لا يمكن قراءتها، والنسخة المستعادة لا تحتوي ميزانيات، فسيبقى ملف الميزانيات كما هو."
    /**
     * COMPOSED BY THE AGENT (22 Dec 2026) for the owner to reword: a backup that failed on a book whose budgets file will not open. Names
     * the file and the way out, so the failure is not a bare «فشل».
     */
    const val backupFailedBudgetsReason = "ملف الميزانيات في هذا الكتاب غير مقروء: النسخة التي تُحفظ لا تحتوي الميزانيات. لاستعادة الميزانيات، افتح نسخة احتياطية تحتوي عليها من شاشة الاستعادة."
    const val budgetsRestoreNotCleared = "استُعيدت النسخة، لكن ملف الميزانيات الحالي لا يمكن قراءته فلم يُحذف وبقي كما هو. النسخة المستعادة لا تحتوي ميزانيات."
    const val budgetDiscardAsk = "تُلغى التعديلات غير المحفوظة؟"
    const val budgetDiscard = "إلغاء التعديلات"
    const val budgetKeepEditing = "متابعة التعديل"
    // ---- the budget warning, as a notification ----
    const val budgetAlertChannel = "تحذير الميزانية"
    const val budgetAlertTitle = "تحذير الميزانية"
    fun budgetAlertLine(category: String, spentMinor: Long, budgetedMinor: Long, currency: String, passed: Boolean): String =
        category + ": " + app.qayyid.domain.amountText(spentMinor, currency) + " من " + app.qayyid.domain.amountText(budgetedMinor, currency) +
            if (passed) " — تجاوز" else " — قارب 80%"
    // ---- the same two thresholds, said on the card ----
    const val budgetTagEighty = "قارب 80%"
    const val budgetTagOver = "تجاوز"
    const val budgetViewLines = "البنود"
    const val budgetViewPeople = "المسؤولون"
    const val budgetNoResponsible = "بلا مسؤول"
    fun budgetDeleteWarn(name: String) = "تُحذف ميزانية «" + name + "» وباقي حركاتك في الصندوق كما هي. لا يمكن التراجع."
    const val budgetExport = "كشف"
    const val budgetExportTitle = "تصدير كشف الميزانية"
    const val budgetStatementTitle = "كشف الميزانية"
    const val budgetIncludeDetails = "تضمين تفاصيل المصروفات"
    const val budgetColCategory = "البند"
    const val budgetColResponsible = "المسؤول"
    const val budgetColBudgeted = "المخصص"
    const val budgetColSpent = "المصروف"
    const val budgetColRemaining = "المتبقي"
    const val budgetColOver = "التجاوز"
    const val budgetColUsage = "النسبة"
    const val budgetSummaryTotal = "الإجمالي"
    /**
     * The column totals at the foot of a budget statement, which are NOT the net: each line's positive remainder and each
     * line's overrun are added separately, so they never cancel. Composed by the agent, for Hameed to reword: the label
     * has to say that, or a merchant reads «المتبقي» at the top and a different figure under the same word at the bottom.
     */
    const val budgetSummaryTotalLines = "مجموع البنود"
    const val budgetColRemainingLines = "متبقي البنود"
    const val budgetColOverLines = "تجاوز البنود"
    const val budgetDetailsTitle = "تفاصيل المصروفات"
    const val budgetExportCopied = "تم نسخ كشف الميزانية"
    const val budgetShareOther = "مشاركة الملف"
    fun sendBudgetReportWhatsapp(fmtLabel: String) = "إرسال كشف الميزانية عبر واتساب ($fmtLabel)"
    /**
     * COMPOSED BY THE AGENT, not the owner's wording: it says where a budget's spend comes from, in one line on the card. It is here to be
     * reworded - the meaning is "the spending is counted from the cashbook", nothing more (20 Dec 2026).
     */
    const val budgetSpendFromCashbook = "الإنفاق محسوب من دفتر النقدية"
    const val budgetDailyAllowance = "المتاح يومياً"
    fun budgetDaysLeft(days: Int) = when {
        days <= 1 -> "باقي يوم واحد"
        days == 2 -> "باقي يومان"
        days in 3..10 -> "باقي $days أيام"
        else -> "باقي $days يوماً"
    }
    const val budgetUnbudgeted = "خارج البنود"
    const val budgetIncludeDetailsOn = "مفعّل ✓"
    const val budgetIncludeDetailsOff = "ملخص فقط"
    const val budgetDetailsSubtitle = "عرض قائمة الحركات اليومية داخل الكشف"

    // Shared box: the group a book's daily file is sent to. The app knows which files arrived on THIS phone and
    // nothing about what other phones sent, so every word here says only what it can prove.
    const val boxTitle = "مشاركة الدفتر"
    const val boxOff = "الدفتر على هذا الهاتف وحده"
    const val boxOffNote = "أنشئ صندوقًا وأرسل رمزه إلى شريكك، أو انضم إلى صندوقه. يبقى الدفتر على هاتفك، ويُرسل كل يوم ما تغيّر فيه."
    const val boxCreate = "إنشاء صندوق"
    const val boxName = "اسم الصندوق"
    const val boxNameHint = "مثال: محل الحاج سالم"
    fun boxCreatedWith(code: String) = "أُنشئ الصندوق. رمزه: $code. أرسله إلى من يشاركك الدفتر."
    const val boxCopyCode = "نسخ الرمز"
    const val boxJoin = "الانضمام إلى صندوق"
    const val boxCode = "رمز الصندوق"
    const val boxCodeHint = "الصق الرمز الذي أرسله لك شريكك"
    const val boxWrongCode = "هذا ليس رمز صندوق. لم يتغير شيء."
    const val boxJoined = "انضممت إلى الصندوق. أرسل حركات يومك، واستورد ما يرسلونه."
    const val boxLeave = "مغادرة الصندوق"
    const val boxLeaveWarn = "يبقى الدفتر كما هو على هذا الهاتف، وتتوقف المشاركة فقط."
    const val boxMembers = "الأعضاء"
    fun boxMemberLastFile(name: String, date: String) = "$name، آخر ملف وصل منه: $date"
    fun boxMemberNoFile(name: String) = "$name، لم يصل منه ملف بعد"
    const val boxMembersNote = "هذا ما وصل إلى هذا الهاتف فقط. لا يستطيع التطبيق أن يعرف هل أرسل غيرك ملفه."
    const val boxExport = "إرسال حركات اليوم"
    /** Arabic counts, the same rule every other count in the app uses: one, two, three to ten, then the singular again. */
    private fun moves(n: Int) = entriesCount(n.toLong())
    fun boxExportReady(n: Int) = "جاهز للإرسال: " + moves(n)
    const val boxExportNothing = "لا توجد حركات جديدة اليوم. لا شيء يُرسل."
    /** Composed by the agent, for Hameed to reword: the section now sends the day the merchant picks, not only today, so its title cannot say "today". */
    const val boxExportSection = "إرسال حركات يوم"
    /** Composed by the agent, for Hameed to reword: the send button when a past day is picked; it names the day so the merchant knows which file leaves. */
    fun boxExportDay(day: String) = "إرسال حركات يوم $day"
    /** Composed by the agent, for Hameed to reword: a picked past day with nothing in it; the today line above says "today" and would be false here. */
    const val boxExportPastNothing = "لا توجد حركات في هذا اليوم. لا شيء يُرسل."
    /** Composed by the agent, for Hameed to reword: what re-sending a past day does, and what it does not do, on the other phone. */
    const val boxExportPastNote = "إعادة إرسال يوم سبق إرساله لا تغيّر شيئًا عند من وصلته حركاته، وتُسلّمها لمن فاته الملف أو أُغلق الإرسال قبله."
    const val boxExportWarnTitle = "الملف يغادر هاتفك"
    /** The warning text exactly as it was given, kept in one copy only, so two versions of the same warning cannot drift apart. */
    const val boxExportWarnText = "الملف فيه أسماء عملاء ومبالغ. سيُرسل إلى جروب واتساب ويُحفظ في نسخ المحادثة. أرسله إلى المعنيين فقط"
    const val boxExportSend = "إرسال الملف"
    /** The one cancel the shared-box dialogs use: the app had no plain "cancel" button to reuse. */
    const val boxCancel = "إلغاء"
    const val boxExportHandedOff = "فُتح واتساب. الملف لم يخرج من هاتفك حتى تختار المحادثة وتؤكد."
    /**
     * Composed by the agent, for Hameed to reword: today's file already left the phone, and the rows in the window are the
     * same ones. The count alone read as "new work waiting" after a handoff; this says what it is, and the send button
     * stays live because sending the same day again is the way back from a cancelled handoff.
     */
    fun boxExportSentAlready(n: Int) = "أُرسل ملف اليوم من قبل، والحركات نفسها: " + moves(n) + ". الإرسال مرة أخرى ممكن إن لم يصل."
    const val boxNagTitle = "لم ترسل حركات اليوم"
    const val boxNagText = "أرسل ملف اليوم إلى من يشاركك الدفتر، وإلا بقي دفتره ناقصًا."
    const val boxNagAction = "إرسال الآن"
    const val boxImport = "استيراد ملف"
    /** The file a partner sends arrives on WhatsApp, and the way into the book is this button: said on the screen, not left to be guessed. */
    const val boxImportHint = "وصل ملف من شريكك؟ اضغط استيراد ملف واختر الملف الذي وصلك."
    fun boxImportFrom(device: String) = "ملف من هاتف $device"
    const val boxImportConfirm = "استيراد"
    fun boxImportDone(added: Int, updated: Int) = "تمّ. الجديد: " + moves(added) + "، والمحدَّث: " + moves(updated) + "."
    const val boxImportNothing = "لم يصل جديد: كل ما في الملف موجود عندك."
    fun boxImportKept(n: Int) = "بقيت نسختك الأحدث في " + moves(n) + "."
    /** H5, composed by the agent, for Hameed to reword: the rest of the kept entries after the first few are listed. */
    /** H3, composed by the agent, for Hameed to reword: past days with changes that this phone never sent. */
    fun boxUnsentDays(n: Int) = counted(n.toLong(), "يوم سابق فيه حركات لم يُرسل", "يومان سابقان فيهما حركات لم يُرسلا", "أيام سابقة فيها حركات لم تُرسل", "يومًا سابقًا فيها حركات لم تُرسل")

    /**
     * Said when this book has no record at all of what it handed to this box.
     *
     * A phone that joined without a restore cannot know what another phone sent, and a screen that shows no unsent days there is
     * implying "none", which is a claim nobody can make. THE OWNER'S OWN SENTENCE, not the agent's: he shortened the agent's longer
     * draft himself on 14 Dec 2026 and gave it back word for word. Nothing follows it.
     */
    const val boxHistoryUnknown = "السجل السابق غير معروف هنا."
    /** H1, composed by the agent, for Hameed to reword: two people of one name after a sync are named, never merged. */
    fun boxSameNames(names: List<String>) = "في دفترك أكثر من شخص بالاسم نفسه: " + names.joinToString("، ") + ". قد يكون كلٌّ منهما أُضيف من هاتف مختلف. راجعهما ولا يُدمجان تلقائيًا."
    fun boxImportKeptMore(n: Int) = "وغيرها: " + moves(n)
    /** Composed by the agent, for Hameed to reword: a cancellation whose row still carries a live placement here. */
    fun boxImportReversalNeedsVoid(reference: String) = "في الملف إلغاء لحركة ما زال عليها توزيع قائم في دفترك" +
        (if (reference.isEmpty()) "" else " (" + reference + ")") + ". ألغِ التوزيع عندك، ثم أرسل الملف نفسه مرة أخرى."
    /** Composed by the agent, for Hameed to reword: rows left out because the row they depend on is not in this book yet. */
    fun boxImportExcluded(n: Int) = "لم تُطبَّق " + moves(n) + " لأن الحركة التي تتبعها ليست في دفترك بعد. أرسل يومها من الهاتف الآخر، ثم أرسل هذا الملف مرة أخرى."
    /** Composed by the agent, for Hameed to reword: a label this book already held, so the incoming row took a new one. */
    fun boxImportRenumbered(pairs: List<String>) = "أرقام كانت مستعملة عندك لحركات أخرى، فنزلت الحركة الواردة برقم جديد: " +
        pairs.joinToString("، ")
    fun boxImportRejected(n: Int) = "لم تُطبَّق " + moves(n) + ": وقتها متقدم على ساعة هذا الهاتف بأكثر من يوم. اطلب من صاحبه أن يصحّح ساعة هاتفه."
    /**
     * The other reason a row is not applied, kept apart from the clock line: a date that does not parse, or a due date before the movement's
     * own date. Composed by the agent, for Hameed to reword.
     */
    fun boxImportRejectedBadDate(n: Int) = "لم تُطبَّق " + moves(n) + ": تاريخها غير صالح، أو تاريخ الاستحقاق قبل تاريخ الحركة نفسها. اطلب من صاحبه أن يصحّحها."
    const val boxImportLocked = "في الملف حركة تخالف حركة محفوظة عندك في مبلغها أو طرفها. لم يُستورد شيء. اطلب من صاحب الملف أن يرسله من جديد."
    /**
     * The file's placement and the merchant's own placement on the same payment cannot both stand: together they spend
     * more than the payment holds. Both ways out are named, each with the step that follows it, and the screen is called
     * by its own title. The last sentence says what to do once the import lands: the money is then unplaced, and placing
     * it is the merchant's own act, not something the file can decide.
     */
    const val boxImportPlacementClash = "لم يُستورد شيء: توزيع الدفعة في الملف يخالف توزيعًا قائمًا على نفس الدفعة. لم يتغير شيء في دفترك. ألغِ توزيعك من «توزيع الدفعة على الديون»، أو ألغِ توزيعه من الجهاز الآخر، ثم أعد الاستيراد. بعد الاستيراد وزّع الدفعة بنفسك."
    const val boxImportForeign = "هذا الملف لصندوق آخر. لم يتغير شيء."
    // PROVISIONAL WORDING, awaiting Hameed: a box file that arrives while the personal mode is active is refused with this line,
    // because the box is the business book's and "no box yet" would be false.
    const val boxImportBusinessOnly = "صندوق المشاركة يخص الوضع التجاري. لم يُستورد الملف."
    /** A phone that is in no box must not take anyone's file. */
    const val boxImportNoBox = "هذا الهاتف ليس في صندوق بعد. افتح مشاركة الدفتر وانضم إلى صندوق شريكك أولًا."
    const val boxImportChecksum = "الملف تغيّر بعد إرساله. لم يتغير شيء."
    const val boxImportNewer = "الملف من إصدار أحدث من التطبيق. حدّث التطبيق ثم أعد المحاولة. لم يتغير شيء."
    /** The file is readable, but its amounts are in a currency this build reads at a different number of decimal places. */
    const val boxImportScale = "الملف فيه مبالغ بعملة يقرأها هذا التطبيق بخانات عشرية مختلفة. حدّث التطبيق ثم أعد المحاولة. لم يتغير شيء."
    const val boxImportCorrupt = "الملف ناقص أو غير مقروء. لم يتغير شيء."
    const val boxImportBadFile = "هذا ليس ملف صندوق من قيّد. لم يتغير شيء."
    fun boxImportReactivated(names: List<String>) = "عاد إلى القائمة بسبب قيد في هذا الملف، لأن عليه رصيدًا غير صفري: " + names.joinToString("، ")
    fun boxImportKeptActive(names: List<String>) = "وصل مؤرشفًا من هذا الملف وعليه رصيد غير صفري، فبقي نشطًا: " + names.joinToString("، ")
    fun boxImportCameBack(names: List<String>) = "وصل نشطًا من هذا الملف بعد أن كان مؤرشفًا هنا: " + names.joinToString("، ")
    fun restoreReactivated(names: List<String>) = "رصيد غير صفري: سيبقى هؤلاء نشطين ولن يُؤرشفوا: " + names.joinToString("، ")
    const val boxImportPartyHasBalance = "تعذّر الاستيراد: العميل لا يزال عليه دين، ولا يمكن أرشفته قبل السداد. لم يتغيّر شيء."
    const val boxImportPartiesOnly = "تم استيراد تغييرات العملاء. لم تُضف قيود."
    const val boxImportFailed = "تعذّر الحفظ. لم يتغير شيء في دفترك."

    // Wording approved by the owner (2026-12-06).
    // The personal mode's first entry only: one prompt, skippable for good, asking for a folder and offering the switch.
    // A new personal mode starts with automatic backup off and no folder; nothing is inherited from the business mode.
    const val personalBackupPromptTitle = "النسخ الاحتياطي التلقائي للوضع الشخصي"
    const val personalBackupPromptLine1 = "الوضع الشخصي يبدأ بدون نسخ احتياطي تلقائي وبدون مجلد محدد."
    const val personalBackupPromptLine2 = "يمكنك اختيار مجلد لحفظ النسخ، ثم تشغيل النسخ التلقائي الآن أو لاحقًا من الإعدادات."
    const val personalBackupPromptPickFolder = "اختيار مجلد"
    const val personalBackupPromptLater = "لاحقًا"
    /** Per-currency totals on the estimate card, and the note that no rate is stored anywhere. */
    const val estPerCurrency = "كل عملة لوحدها"
    const val estPerCurrencyNote = "بدون تحويل: كل عملة معروضة بمبلغها، ومافيش جمع بين العملات."
    const val ratesNotStored = "أسعار الصرف لم تُعد تُحفظ: تتكتب في «عرض بعملة واحدة» في كل مرة، وتبقى لهذه الجلسة فقط."
    /** One-currency view: a display mode for the session only. */
    const val oneCurrencyOn = "عرض بعملة واحدة"
    fun oneCurrencyIn(name: String) = "بعملة " + name
    const val oneCurrencyPick = "اعرض الكل بعملة واحدة"
    /** The marker under a converted figure: the statement's own word for its converted table, with the currency named. */
    fun estimateIn(name: String) = "تقدير بعملة " + name
    const val oneCurrencyNote = "عرض فقط: الأرقام المكتوبة في الدفتر لا تتغيّر. اكتب سعر الصرف هنا في كل مرة، ولا يُحفظ شيء، وينتهي الوضع عند إغلاق التطبيق."
    const val oneCurrencyRateAsk = "سعر الصرف لكل عملة عندك:"
    const val oneCurrencyApply = "تم"
    const val oneCurrencyOff = "إلغاء العرض"
    /**
     * The one spelling of "not converted, there was no rate", with its colon: the same string on screen and in every
     * statement format. One constant, so the two can never drift apart again.
     */
    const val oneCurrencyMissing = "لم تُحوَّل (بلا سعر):"

    /**
     * The missing-rate note on the app's figures, in the owner's words of 2026-12-08: the currency's full name, then the reason and
     * the consequence. The name is the app's own [currencyName], the words the sheet and the statement use, so two currencies that
     * share a short word («ريال») can never be read as one another.
     *
     * No isolate marks: the sentence is Arabic only, so it already reads right to left as one unit, and a right-to-left isolate whose
     * closing mark can be lost in the semantics text is a screen-reader hazard for nothing. Run 48095551470 showed exactly that: the
     * app emitted U+2067 … U+2069, and the semantics text carried the opening mark and not the closing one.
     */
    fun noRateFor(name: String) = name + ": " + noRateTail
    const val noRateTail = "بدون سعر صرف، غير محسوب في الإجمالي"
    /** The short form, for a table row or a currency bar that already carries its own currency. */
    const val noRateShort = "بدون سعر صرف"

    // Affected single-currency figures and Cashbook rows, approved by the owner on 15 Dec 2026.
    fun excludedNoRate(name: String) = "$name: بدون سعر صرف، غير محسوبة في الإجمالي"
    fun excludedTooLarge(name: String) = "$name: المبلغ أكبر من الحد الأقصى، غير محسوبة في الإجمالي"
    fun dayExcludedNoRate(name: String) = "الإجمالي لا يشمل: $name بدون سعر صرف"
    fun dayExcludedTooLarge(name: String) = "الإجمالي لا يشمل: $name، المبلغ أكبر من الحد الأقصى"

    /**
     * The one-currency statement and export: the two tables in the document and the rates line at its end.
     *
     * The owner's words, given on 2026-12-08 through the peer, kept exactly as he wrote them. The rates line ends with
     * an ellipsis and the date follows it, so it is a prefix: [statementRatesOn] + " " + the formatted date. The no-rate
     * marker is the prefix too: [oneCurrencyMissing] + " " + the currency's name.
     */
    const val statementRealCurrencies = "العملات كما هي"
    const val statementEstimateOneCurrency = "تقدير بعملة واحدة"
    const val statementRatesOn = "الأسعار المستخدمة بتاريخ …"
}

/**
 * The personal book's own words. Everything the personal mode says differently from the business book lives here, so changing a
 * word is one line and the business copy is never touched by a personal decision.
 *
 * Approved by the owner (2026-12-07): the wording is final, and it is not to be changed without him.
 */
object P {
    // The personal book's own words for the same two entry sources (CashbookScreens.kt:1896-1897).
    const val cashClosingCollections = "تحصيل دين"
    const val cashClosingSupplierPayments = "سداد دين"
    /** The party tabs, named for the debt and not for a customer or a supplier: «عليهم دين» is the receivable side and «لهم دين» the
     *  payable one. The owner's words (2026-12-07): only the names change in the personal book, every feature stays. */
    /** The owner's own labels for the personal bar (12 Dec 2026): «الديون» and «الصندوق», in his words as he wrote them. */
    const val debtsTab = "الديون"
    /** The owner's word for the personal book's one people list (12 Dec 2026), the tab that replaces the two side lists there. */
    const val people = "الأشخاص"
    const val cashbookTab = "الصندوق"
    const val debtors = "عليهم دين"
    const val creditors = "لهم دين"
    /** One party on a statement: the debt's own words, not a customer and not a supplier. */
    const val partyDebtor = "عليه دين"
    const val partyCreditor = "له دين"
    /** A personal balance of exactly zero stands neither way: the owner's word for it (10 Dec). The business book's zero is
     *  unchanged: a customer settled to zero keeps the debt header over a bare 0, which he confirmed the same morning. */
    const val settledAccount = "الحساب مصفى"
    /** The personal statement's wallet line: his words (10 Dec), not the business book's «رصيد المحفظة عنده». */
    const val walletBalance = "رصيد المحفظة"
    /**
     * The personal Home's two debt blocks, in the owner's own words (19 Dec 2026): the block that is owed TO him and the block he owes.
     * They name the debt, not a customer or a supplier, because the personal book has neither.
     */
    const val receivableTitle = "ديون لي"
    const val payableTitle = "ديون علي"
    const val walletHeldByPeople = "أرصدة أشخاص عندك"
    const val purchasesMonth = "مشتريات"
    /** The title over the personal Home's statistics block (owner's word, 19 Dec 2026). */
    const val statisticsTitle = "إحصائيات"
    /** The four figures inside it, in his own words: cash box first, then the debts, bare - the period is said once, under the title. */
    const val statsCashOut = "المصروف"
    const val statsCashIn = "المدخولات"
    const val statsDebtMine = "ديون لي"
    const val statsDebtOnMe = "ديون علي"
    /** The selector's three words and the line under the title that follows it. «هذا الشهر» is his; the other two are composed-by-agent. */
    const val statsWeek = "أسبوع"
    const val statsMonth = "شهر"
    const val statsYear = "سنة"
    const val periodThisWeek = "هذا الأسبوع"
    const val periodThisYear = "هذه السنة"
    const val emptyHome = "لا توجد حركات بعد. أضف أول شخص وابدأ."
    const val addFirstPerson = "أضف أول شخص"
    const val emptyDebtors = "لا يوجد من عليه دين"
    const val emptyCreditors = "لا يوجد من له دين"
    const val newPerson = "إضافة شخص"
    const val bookName = "اسم الدفتر"
    const val bookNameEdit = "تعديل اسم الدفتر"
    const val kindDebtor = "عليه دين"
    const val kindCreditor = "له دين"
    const val alsoCreditor = "له دين أيضًا"
    const val alsoDebtor = "عليه دين أيضًا"
    const val addNewPersonNamed = "إضافة شخص جديد باسم"
    const val newPersonTitle = "شخص جديد"
    const val personEdit = "تعديل بيانات الشخص"
    const val personDelete = "حذف الشخص"
    const val personDeleteWarn = "سيُخفى الشخص من القوائم، وتبقى حركاته في الدفتر."
    const val collectionEmpty = "لا يوجد من عليه دين الآن"
    const val allDebtors = "جميع من عليهم دين"
    const val agingTitle = "عمر ديون الأشخاص"
    const val agingColumn = "الأشخاص"
    const val agingHint = "اضغط على أي صف لعرض أسماء الأشخاص في هذه المدة"
    const val cashbookNote = "متابعة المدخولات والمصروفات مع احتساب دفعات الأشخاص تلقائيًا"
    const val cashAutoBadge = "شامل دفعات الأشخاص تلقائيًا"
    /** The cashbook's two automatic lines, named by the debt instead of by a customer or a supplier. Both words are the ones
     *  the personal cash rows already use («تحصيل دين», «سداد دين»); the closing card and the source filter need the short form
     *  without «تلقائي · » in front of it. */
    const val cashSourceDebt = "تلقائي · تحصيل دين"
    const val cashSourcePayment = "تلقائي · سداد دين"
    fun peopleOweMeCount(n: Long) = S.counted(n, "شخص واحد عليه دين", "شخصان عليهما دين", "أشخاص عليهم دين", "شخصًا عليهم دين", zero = "لا يوجد أشخاص عليهم دين")
    fun peopleIOweCount(n: Long) = S.counted(n, "شخص واحد له دين", "شخصان لهما دين", "أشخاص لهم دين", "شخصًا لهم دين", zero = "لا يوجد أشخاص لهم دين")
}
