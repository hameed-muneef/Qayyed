export const FREE_LIMIT = 30
export const PLANS = {
  free: { name: 'مجاني', price: '0', features: ['حتى 30 عميل', 'عرض الحسابات', 'تذكير واتساب بضغطة', 'تحميل بياناتك في أي وقت'] },
  pro: { name: 'برو', monthly: 5, yearly: 45, features: ['عدد عملاء مفتوح', 'كشف حساب PDF للعميل', 'أكثر من عملة', 'تذكير تلقائي بموعد الدفع (قريبًا)'] },
  business: { name: 'بيزنس', monthly: 12, features: ['كل ما في برو', 'أكثر من فرع', 'موظفون بصلاحيات تحدّدها'] },
}
export const PAID_FEATURES = { pdf: 'pro', multicurrency: 'pro', reminders: 'pro', staff: 'business' }
const rank = { free: 0, pro: 1, business: 2 }
export const hasFeature = (plan, f) => rank[plan] >= rank[PAID_FEATURES[f]]
export const canAddCustomer = (plan, count) => plan !== 'free' || count < FREE_LIMIT
export const WALLETS = {
  YE: [{ id: 'kuraimi', name: 'الكريمي', number: '3000000001' }, { id: 'jawwali', name: 'جوالي', number: '771000000' }, { id: 'onecash', name: 'ون كاش', number: '772000000' }],
  EG: [{ id: 'vodafone_cash', name: 'فودافون كاش', number: '01000000000' }, { id: 'instapay', name: 'إنستاباي', number: 'qayyed@instapay' }],
}
