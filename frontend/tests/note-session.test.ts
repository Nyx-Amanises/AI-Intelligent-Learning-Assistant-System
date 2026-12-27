import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import http from '@/api/http'
import { updateNoteApi } from '@/api/modules/note'
import { useUserStore } from '@/stores/user'

vi.mock('@/router', () => ({
  default: { currentRoute: { value: { path: '/login' } } }
}))

describe('笔记请求与登录会话', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    useUserStore().setLogin('first-session', { id: 7 })
  })

  it.each(['HTTP', '业务'])('切换账号后旧请求的%s 401 不会影响新会话', async (kind) => {
    let sentAuthorization: unknown
    http.defaults.adapter = async (config) => {
      sentAuthorization = config.headers.Authorization
      const data = { code: 401, message: '会话已过期' }
      if (kind === 'HTTP') throw { config, response: { status: 401, data } }
      return { config, data, status: 200, statusText: 'OK', headers: {} }
    }
    const request = updateNoteApi(9, { title: '原账号草稿', version: 1 })
    useUserStore().setLogin('second-session', { id: 8 })
    await expect(request).rejects.toThrow('会话已过期')
    expect(sentAuthorization).toBe('Bearer first-session')
    expect(useUserStore().profile?.id).toBe(8)
    expect(useUserStore().token).toBe('second-session')
  })

  it('当前账号的登录失效响应仍然触发退出', async () => {
    http.defaults.adapter = async (config) => ({
      config,
      data: { code: 401, message: '会话已过期' },
      status: 200,
      statusText: 'OK',
      headers: {}
    })
    await expect(updateNoteApi(9, { version: 1 })).rejects.toThrow('会话已过期')
    expect(useUserStore().token).toBe('')
    expect(useUserStore().profile).toBeNull()
  })
})
