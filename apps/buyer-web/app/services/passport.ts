// 壳登录与会员接口（buyer-api /buyer/passport/**、/buyer/common/**）
import type { BuyerApi } from '~/utils/buyer-api'
import type { SessionTokens } from '~/utils/session'
import type { ShellClientType } from '~/utils/terminal'

/** 壳 VerificationEnums：登录、绑定手机号、绑定邮箱、找回密码 */
export const VERIFICATION_LOGIN = 'LOGIN'
export const VERIFICATION_BIND_MOBILE = 'BIND_MOBILE'
export const VERIFICATION_BIND_EMAIL = 'BIND_EMAIL'
export const VERIFICATION_FIND_USER = 'FIND_USER'

export type VerificationScene =
  | typeof VERIFICATION_LOGIN
  | typeof VERIFICATION_BIND_MOBILE
  | typeof VERIFICATION_BIND_EMAIL
  | typeof VERIFICATION_FIND_USER

export interface SliderChallenge {
  backImage: string
  slidingImage: string
  randomY: number
  originalWidth: number
  originalHeight: number
  sliderWidth: number
  sliderHeight: number
}

export interface Member {
  id: string
  username: string
  nickName?: string
  mobile?: string | null
  email?: string | null
  face?: string
}

export const sliderChallenge = (api: BuyerApi, scene: VerificationScene = VERIFICATION_LOGIN) =>
  api.get<SliderChallenge>(`/buyer/common/slider/${scene}`)

export const verifySlider = (api: BuyerApi, xPos: number, scene: VerificationScene = VERIFICATION_LOGIN) =>
  api.post<boolean>(`/buyer/common/slider/${scene}`, { query: { xPos: Math.round(xPos) } })

export const sendLoginSms = (api: BuyerApi, mobile: string, uuid?: string) =>
  api.get<unknown>(`/buyer/common/sms/${VERIFICATION_LOGIN}/${encodeURIComponent(mobile.trim())}`, uuid ? { headers: { uuid } } : undefined)

export const sendLoginEmail = (api: BuyerApi, email: string, uuid?: string) =>
  api.get<unknown>(`/buyer/common/email/${VERIFICATION_LOGIN}/${encodeURIComponent(email.trim())}`, uuid ? { headers: { uuid } } : undefined)

export const smsLogin = (api: BuyerApi, clientType: ShellClientType, mobile: string, code: string, uuid?: string) =>
  api.post<SessionTokens>('/buyer/passport/member/smsLogin', {
    form: { mobile: mobile.trim(), code: code.trim() },
    headers: { clientType, ...(uuid ? { uuid } : {}) },
  })

export function emailLogin(
  api: BuyerApi,
  clientTypeOrEmail: ShellClientType | string,
  emailOrCode: string,
  codeOrUuid?: string,
  uuid?: string,
): Promise<SessionTokens> {
  const hasClientType = clientTypeOrEmail === 'PC' || clientTypeOrEmail === 'H5'
  const clientType: ShellClientType = hasClientType ? clientTypeOrEmail : 'PC'
  const email = (hasClientType ? emailOrCode : clientTypeOrEmail).trim()
  const code = (hasClientType ? codeOrUuid ?? '' : emailOrCode).trim()
  const resolvedUuid = hasClientType ? uuid : codeOrUuid
  return api.post<SessionTokens>('/buyer/passport/member/emailLogin', {
    form: { email, code },
    headers: { clientType, ...(resolvedUuid ? { uuid: resolvedUuid } : {}) },
  })
}

export const sendBindEmail = (api: BuyerApi, email: string, uuid?: string) =>
  api.get<unknown>(`/buyer/common/email/${VERIFICATION_BIND_EMAIL}/${encodeURIComponent(email.trim())}`, uuid ? { headers: { uuid } } : undefined)

export const bindEmail = (api: BuyerApi, email: string, code: string, uuid?: string) =>
  api.post<unknown>('/buyer/passport/member/bindEmail', {
    form: { email: email.trim(), code: code.trim() },
    auth: 'required',
    ...(uuid ? { headers: { uuid } } : {}),
  })

export const sendBindSms = (api: BuyerApi, mobile: string, uuid?: string) =>
  api.get<unknown>(`/buyer/common/sms/${VERIFICATION_BIND_MOBILE}/${encodeURIComponent(mobile.trim())}`, uuid ? { headers: { uuid } } : undefined)

export const bindMobile = (api: BuyerApi, mobile: string, code: string, uuid?: string) =>
  api.post<unknown>('/buyer/passport/member/bindMobile', {
    form: { mobile: mobile.trim(), code: code.trim() },
    auth: 'required',
    ...(uuid ? { headers: { uuid } } : {}),
  })

/** 壳密码登录收 md5 后的密码（与老买家端一致） */
export const passwordLogin = (api: BuyerApi, clientType: ShellClientType, username: string, passwordMd5: string) =>
  api.post<SessionTokens>('/buyer/passport/member/userLogin', { form: { username: username.trim(), password: passwordMd5 }, headers: { clientType } })

export const currentMember = (api: BuyerApi) =>
  api.get<Member>('/buyer/passport/member', { auth: 'required' })

export const logout = (api: BuyerApi) =>
  api.post<unknown>('/buyer/passport/member/logout', { auth: 'required' })
