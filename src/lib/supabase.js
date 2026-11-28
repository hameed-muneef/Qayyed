import { createClient } from '@supabase/supabase-js'
// Real backend is optional. Without these env vars the app runs in demo mode (local data, demo OTP 123456).
const URL_ = import.meta.env.VITE_SUPABASE_URL
const KEY = import.meta.env.VITE_SUPABASE_ANON_KEY
export const configured = Boolean(URL_ && KEY)
export const supabase = configured ? createClient(URL_, KEY, { auth: { persistSession: true, autoRefreshToken: true } }) : null

export async function sendOtp(phone) {
  const { error } = await supabase.auth.signInWithOtp({ phone: normalizePhone(phone) })
  if (error) throw error
}
export async function verifyOtp(phone, token) {
  const { data, error } = await supabase.auth.verifyOtp({ phone: normalizePhone(phone), token, type: 'sms' })
  if (error) throw error
  return data.user
}
export const normalizePhone = (p) => '+' + String(p).replace(/[^\d]/g, '')
export async function getAccessToken() {
  if (!configured) return null
  const { data } = await supabase.auth.getSession()
  return data.session?.access_token || null
}
// Finds the merchant row for the signed-in owner, or creates it from the shop profile.
export async function ensureMerchant(userId, profile) {
  const { data: found } = await supabase.from('merchants').select('id').eq('owner_user_id', userId).maybeSingle()
  if (found) return found.id
  const { data, error } = await supabase.from('merchants').insert({
    owner_user_id: userId, phone: normalizePhone(profile.phone), shop_name: profile.shopName,
    business_type: profile.businessType, country: profile.country, base_currency: profile.baseCurrency,
  }).select('id').single()
  if (error) throw error
  return data.id
}
export async function signOut() { if (configured) await supabase.auth.signOut() }
