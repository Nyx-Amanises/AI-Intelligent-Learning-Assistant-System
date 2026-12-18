import { createPinia, setActivePinia } from 'pinia'
import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import LoginView from '@/views/LoginView.vue'

const {
  mockLoginApi,
  mockRegisterApi,
  mockSendPasswordResetCodeApi,
  mockResetPasswordApi,
  mockRouterReplace,
  mockElMessage
} = vi.hoisted(() => ({
  mockLoginApi: vi.fn(),
  mockRegisterApi: vi.fn(),
  mockSendPasswordResetCodeApi: vi.fn(),
  mockResetPasswordApi: vi.fn(),
  mockRouterReplace: vi.fn(),
  mockElMessage: {
    success: vi.fn(),
    error: vi.fn(),
    warning: vi.fn(),
    info: vi.fn()
  }
}))

vi.mock('vue-router', async (importOriginal) => {
  const actual = await importOriginal<typeof import('vue-router')>()
  return {
    ...actual,
    useRoute: () => ({ query: {} }),
    useRouter: () => ({ replace: mockRouterReplace })
  }
})

vi.mock('element-plus', () => ({
  ElMessage: mockElMessage
}))

vi.mock('@/api/modules/auth', () => ({
  loginApi: (...args: unknown[]) => mockLoginApi(...args),
  sendEmailLoginCodeApi: vi.fn(),
  loginByEmailApi: vi.fn(),
  registerApi: (...args: unknown[]) => mockRegisterApi(...args),
  sendEmailRegisterCodeApi: vi.fn(),
  registerByEmailApi: vi.fn(),
  sendPasswordResetCodeApi: (...args: unknown[]) => mockSendPasswordResetCodeApi(...args),
  resetPasswordApi: (...args: unknown[]) => mockResetPasswordApi(...args),
  getOAuthAuthorizeUrlApi: vi.fn()
}))

describe('忘记密码邮箱验证码重置流程', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    mockSendPasswordResetCodeApi.mockReset()
    mockResetPasswordApi.mockReset()
    mockElMessage.success.mockReset()
  })

  it('可切换至找回密码、发送邮箱验证码并倒计时、完成重置后回到登录态', async () => {
    vi.useFakeTimers()
    mockSendPasswordResetCodeApi.mockResolvedValue({
      data: {
        data: {
          maskedEmail: '31***9@qq.com',
          expireSeconds: 300,
          cooldownSeconds: 60
        }
      }
    })
    mockResetPasswordApi.mockResolvedValue({ data: { code: 200 } })

    const wrapper = mount(LoginView, {
      global: {
        stubs: {
          AppIcon: true,
          BrandLogo: true,
          RouterLink: { template: '<a><slot /></a>' }
        }
      }
    })

    // 点击“忘记密码？”进入重置密码视图
    const forgotBtn = wrapper.find('button.auth-inline-link')
    expect(forgotBtn.text()).toContain('忘记密码')
    await forgotBtn.trigger('click')
    expect(wrapper.find('#login-form-title').text()).toBe('找回密码')

    // 输入绑定邮箱并点击“获取验证码”
    await wrapper.find('#reset-account').setValue('3111471949@qq.com')
    const codeBtn = wrapper.find('button.auth-code-btn')
    await codeBtn.trigger('click')
    await flushPromises()

    expect(mockSendPasswordResetCodeApi).toHaveBeenCalledWith({ account: '3111471949@qq.com' })
    expect(wrapper.text()).toContain('31***9@qq.com')
    expect(codeBtn.attributes('disabled')).toBeDefined()
    expect(codeBtn.text()).toContain('60s 后重发')

    // 填写验证码与新密码并提交
    await wrapper.find('#reset-code').setValue('123456')
    await wrapper.find('#reset-newPassword').setValue('NewPass2026')
    await wrapper.find('#reset-confirmPassword').setValue('NewPass2026')
    await wrapper.find('form.auth-form').trigger('submit')
    await flushPromises()

    expect(mockResetPasswordApi).toHaveBeenCalledWith({
      account: '3111471949@qq.com',
      code: '123456',
      newPassword: 'NewPass2026',
      confirmPassword: 'NewPass2026'
    })
    expect(wrapper.find('#login-form-title').text()).toBe('登录')
    expect(wrapper.text()).toContain('密码已重置，请使用新密码登录。')
    wrapper.unmount()
  })
})
