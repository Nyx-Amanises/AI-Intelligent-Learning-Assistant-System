import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import MobileStudyCalendar from '@/components/mobile/MobileStudyCalendar.vue'

const { getCheckins, submitCheckin, getAnalytics, success, error } = vi.hoisted(() => ({
  getCheckins: vi.fn(),
  submitCheckin: vi.fn(),
  getAnalytics: vi.fn(),
  success: vi.fn(),
  error: vi.fn()
}))
vi.mock('vue-router', () => ({ RouterLink: {}, useRouter: () => ({ push: vi.fn() }) }))
vi.mock('element-plus', () => ({ ElMessage: { success, error } }))
vi.mock('@/api/modules/checkin', () => ({
  getDailyCheckinOverviewApi: getCheckins,
  submitDailyCheckinApi: submitCheckin
}))
vi.mock('@/api/modules/learningAnalytics', () => ({ getLearningAnalyticsOverviewApi: getAnalytics }))

enableAutoUnmount(afterEach)

function deferred<T>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((done) => {
    resolve = done
  })
  return { promise, resolve }
}

const today = '2026-12-31'
const overview = (checkedInToday: boolean, date = today) => ({
  data: { data: { today: date, checkedInToday, checkinDays: [], recentDays: [] } }
})
const analytics = {
  data: { data: { practiceCountTrend: { granularity: 'DAY', points: [{ startDate: today, count: 3 }] } } }
}
const mountCalendar = () => mount(MobileStudyCalendar, { global: { stubs: { MobileIcon: true } } })
const button = '.mobile-study-calendar__checkin-btn'

describe('移动端学习日历打卡', () => {
  beforeEach(() => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-12-31T23:59:59+08:00'))
    getCheckins.mockReset().mockResolvedValue(overview(false))
    submitCheckin.mockReset().mockResolvedValue(overview(true))
    getAnalytics.mockReset().mockResolvedValue(analytics)
  })

  it('只等打卡概览就能打卡，旧统计返回后保留已打卡、日期标记和练习次数', async () => {
    const slowStats = deferred<typeof analytics>()
    getAnalytics.mockReturnValueOnce(slowStats.promise)
    const wrapper = mountCalendar()
    expect(wrapper.get<HTMLButtonElement>(button).element.disabled).toBe(true)
    await flushPromises()
    await wrapper.get(button).trigger('click')
    await flushPromises()
    expect(wrapper.get(button).text()).toBe('已打卡')
    slowStats.resolve(analytics)
    await flushPromises()
    expect(wrapper.get(button).text()).toBe('已打卡')
    expect(wrapper.get<HTMLButtonElement>(button).element.disabled).toBe(true)
    expect(wrapper.get('[aria-current="date"]').attributes('aria-label')).toContain('已打卡，3 次练习')
    expect(submitCheckin).toHaveBeenCalledTimes(1)
    expect(success).toHaveBeenCalledTimes(1)
  })

  it('提交时切月，旧概览迟到或切回本月读到旧值均不撤销已确认打卡', async () => {
    const post = deferred<ReturnType<typeof overview>>()
    const old = deferred<ReturnType<typeof overview>>()
    submitCheckin.mockReturnValueOnce(post.promise)
    const wrapper = mountCalendar()
    await flushPromises()
    await wrapper.get(button).trigger('click')
    await wrapper.get(button).trigger('click')
    getCheckins.mockReturnValueOnce(old.promise)
    await wrapper.get('[aria-label="上个月"]').trigger('click')
    expect(getCheckins).toHaveBeenCalledTimes(2)
    post.resolve(overview(true))
    await flushPromises()
    old.resolve(overview(false))
    await flushPromises()
    expect(wrapper.get(button).text()).toBe('已打卡')
    await wrapper.get('[aria-label="下个月"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[aria-current="date"]').attributes('aria-label')).toContain('已打卡')
    expect(submitCheckin).toHaveBeenCalledTimes(1)
  })

  it('概览失败时提示重试，练习统计仍可用，重试只请求打卡信息', async () => {
    getCheckins.mockRejectedValueOnce(new Error('断网'))
    const wrapper = mountCalendar()
    await flushPromises()
    expect(wrapper.get('[role="alert"]').text()).toContain('打卡记录暂时无法同步')
    expect(wrapper.get<HTMLButtonElement>(button).element.disabled).toBe(true)
    expect(wrapper.get('[aria-current="date"]').attributes('aria-label')).toContain('3 次练习')
    await wrapper.get('[role="alert"] button').trigger('click')
    await flushPromises()
    expect(wrapper.find('[role="alert"]').exists()).toBe(false)
    expect(wrapper.get<HTMLButtonElement>(button).element.disabled).toBe(false)
    expect(getAnalytics).toHaveBeenCalledTimes(1)
  })

  it('提交超时后重新查询，服务端已打卡时不再允许重复提交', async () => {
    submitCheckin.mockRejectedValueOnce(new Error('超时'))
    const wrapper = mountCalendar()
    await flushPromises()
    getCheckins.mockResolvedValueOnce(overview(true))
    await wrapper.get(button).trigger('click')
    await flushPromises()
    expect(success).not.toHaveBeenCalled()
    expect(error).toHaveBeenCalledWith(expect.stringContaining('重新同步'))
    expect(getCheckins).toHaveBeenCalledTimes(2)
    expect(wrapper.get(button).text()).toBe('已打卡')
  })

  it('未确认的回包不提示成功，重新同步后可重试', async () => {
    submitCheckin.mockResolvedValueOnce(overview(false))
    const wrapper = mountCalendar()
    await flushPromises()
    await wrapper.get(button).trigger('click')
    await flushPromises()
    expect(success).not.toHaveBeenCalled()
    expect(wrapper.get<HTMLButtonElement>(button).element.disabled).toBe(false)
    await wrapper.get(button).trigger('click')
    await flushPromises()
    expect(wrapper.get(button).text()).toBe('已打卡')
  })

  it('北京时间跨年后切到新一天，已打卡状态按新日期重新确认', async () => {
    getCheckins.mockResolvedValueOnce(overview(true)).mockResolvedValueOnce(overview(false, '2027-01-01'))
    const wrapper = mountCalendar()
    await flushPromises()
    expect(wrapper.get(button).text()).toBe('已打卡')
    await vi.advanceTimersByTimeAsync(1100)
    await flushPromises()
    expect(wrapper.get('h2').text()).toBe('2027年1月')
    expect(wrapper.get('[aria-current="date"]').attributes('aria-label')).toContain('2027-01-01')
    expect(wrapper.get(button).text()).toBe('打卡')
    expect(wrapper.get<HTMLButtonElement>(button).element.disabled).toBe(false)
    expect(getCheckins).toHaveBeenCalledTimes(2)
  })
})
