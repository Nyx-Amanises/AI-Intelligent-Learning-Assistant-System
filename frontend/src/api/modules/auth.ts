import http from '@/api/http'

export interface LoginPayload {
  username: string
  password: string
}

export interface RegisterPayload {
  username: string
  password: string
  confirmPassword: string
  nickname?: string
}

export interface SendEmailRegisterCodePayload {
  email: string
}

export interface EmailRegisterPayload {
  email: string
  code: string
}

export interface SendEmailLoginCodePayload {
  email: string
}

export interface EmailLoginPayload {
  email: string
  code: string
}

export interface InitPasswordPayload {
  newPassword: string
  confirmPassword: string
}

export interface UpdateProfilePayload {
  nickname: string
  email?: string | null
}

export interface ChangePasswordPayload {
  oldPassword: string
  newPassword: string
  confirmPassword: string
  emailCode?: string
}

export interface SendPasswordResetCodePayload {
  account: string
}

export interface ResetPasswordPayload {
  account: string
  code: string
  newPassword: string
  confirmPassword: string
}

export interface EmailCodeSendResult {
  maskedEmail: string
  expireSeconds: number
  cooldownSeconds: number
}

export interface SendBindEmailCodePayload {
  email: string
}

export interface VerifyBindEmailPayload {
  email: string
  code: string
}

export interface OAuthProviderItem {
  provider: 'GOOGLE' | 'GITHUB'
  label: string
  configured: boolean
}

export interface UserOAuthBindingItem {
  provider: 'GOOGLE' | 'GITHUB'
  label: string
  configured: boolean
  bound: boolean
  providerUsername?: string | null
  providerEmail?: string | null
  providerAvatar?: string | null
  boundAt?: string | null
}

export const loginApi = (data: LoginPayload) => http.post('/auth/login', data)

export const sendEmailLoginCodeApi = (data: SendEmailLoginCodePayload) =>
  http.post('/auth/login/email/send-code', data)

export const loginByEmailApi = (data: EmailLoginPayload) => http.post('/auth/login/email', data)

export const registerApi = (data: RegisterPayload) => http.post('/auth/register', data)

export const sendEmailRegisterCodeApi = (data: SendEmailRegisterCodePayload) =>
  http.post('/auth/register/email/send-code', data)

export const registerByEmailApi = (data: EmailRegisterPayload) => http.post('/auth/register/email', data)

export const initPasswordApi = (data: InitPasswordPayload) => http.post('/auth/password/init', data)

export const getOAuthProvidersApi = () => http.get<{ code: number; data: OAuthProviderItem[] }>('/auth/oauth/providers')

export const getOAuthAuthorizeUrlApi = (
  provider: 'GOOGLE' | 'GITHUB',
  params?: { mode?: 'login' | 'bind'; redirect?: string }
) =>
  http.get<{ code: number; data: { authorizeUrl: string } }>(`/auth/oauth/${provider.toLowerCase()}/authorize`, {
    params
  })

export const getUserOAuthBindingsApi = () =>
  http.get<{ code: number; data: UserOAuthBindingItem[] }>('/user/oauth/bindings')

export const unbindUserOAuthApi = (provider: 'GOOGLE' | 'GITHUB') =>
  http.delete(`/user/oauth/bindings/${provider.toLowerCase()}`)

export const sendPasswordResetCodeApi = (data: SendPasswordResetCodePayload) =>
  http.post('/auth/password-reset/send-code', data)

export const resetPasswordApi = (data: ResetPasswordPayload) => http.post('/auth/password-reset/confirm', data)

/** 向当前登录用户的绑定邮箱发送修改密码验证码。 */
export const sendChangePasswordCodeApi = () => http.post('/auth/password/send-code')

/** 修改密码成功后旧 token 全部失效，响应 data.token 是当前设备需要换上的新 token。 */
export const changePasswordApi = (data: ChangePasswordPayload) => http.put('/auth/password', data)

export const getProfileApi = () => http.get('/user/profile')

export const updateProfileApi = (data: UpdateProfilePayload) => http.put('/user/profile', data)

export const sendBindEmailCodeApi = (data: SendBindEmailCodePayload) => http.post('/user/email/send-code', data)

export const verifyBindEmailApi = (data: VerifyBindEmailPayload) => http.post('/user/email/verify', data)

export const uploadAvatarApi = (file: File) => {
  const formData = new FormData()
  formData.append('file', file)
  return http.post('/user/avatar', formData, {
    headers: {
      'Content-Type': 'multipart/form-data'
    }
  })
}
