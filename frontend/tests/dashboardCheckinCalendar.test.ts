import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import type { DailyCheckinOverview } from '@/api/modules/checkin'
import DashboardCheckinCard from '@/components/dashboard/DashboardCheckinCard.vue'

const overview: DailyCheckinOverview = {
  today: '2026-12-11',
  checkedInToday: false,
  currentStreak: 1,
  longestStreak: 3,
  totalDays: 3,
  milestoneLabel: '初启新程',
  recentDays: Array.from({ length: 14 }, (_, index) => {
    const date = new Date(Date.UTC(2026, 10, 28 + index)).toISOString().slice(0, 10)
    const checkedIn = date === '2026-12-08' || date === '2026-12-10'
    return { date, today: date === '2026-12-11', checkedIn, moodTag: checkedIn ? '整理' : null }
  }),
  checkinDays: [
    { date: '2026-11-20', today: false, checkedIn: true, moodTag: '专注', studyNote: '完成第一章复习' },
    { date: '2026-12-08', today: false, checkedIn: true, moodTag: '整理' },
    { date: '2026-12-10', today: false, checkedIn: true, moodTag: '整理' }
  ]
}

const mountCard = () =>
  mount(DashboardCheckinCard, {
    attachTo: document.body,
    props: { loading: false, submitting: false, error: false, overview }
  })

describe('首页月视图学习打卡日历', () => {
  it('按自然月展示并标记已打卡日期，支持切换上月查看', async () => {
    const card = mountCard()
    expect(card.get('.checkin-month-label').text()).toBe('2026年12月')
    expect(card.get('.checkin-summary-grid').text()).toContain('2')

    const dates = card.findAll('.calendar-grid__dates button')
    expect(dates).toHaveLength(31)
    expect(dates[0].text()).toBe('1')
    expect(dates[10].text()).toBe('今')
    expect(dates[30].text()).toBe('31')
    expect(dates.filter((button) => button.element.disabled)).toHaveLength(20)

    await dates[7].trigger('click')
    expect(card.get('.checkin-card__selected').text()).toBe('12 月 8 日 · 已打卡')

    await card.get('button[aria-label="上个月"]').trigger('click')
    expect(card.get('.checkin-month-label').text()).toBe('2026年11月')
    const novDates = card.findAll('.calendar-grid__dates button')
    expect(novDates).toHaveLength(30)
    await novDates[19].trigger('click')
    expect(card.get('.checkin-card__selected').text()).toBe('11 月 20 日 · 已打卡')
    card.unmount()
  })

  it('仅保留一键打卡按钮并在打卡成功后更新状态与本月学习天数', async () => {
    const card = mountCard()
    const cta = card.get('.checkin-cta-btn')
    expect(cta.text()).toBe('打卡')

    await cta.trigger('click')
    expect(card.emitted('checkin')?.[0]).toEqual([{}])

    const checked: DailyCheckinOverview = {
      ...overview,
      checkedInToday: true,
      currentStreak: 2,
      recentDays: overview.recentDays.map((day) => (day.today ? { ...day, checkedIn: true } : day)),
      checkinDays: [...(overview.checkinDays || []), { date: '2026-12-11', today: true, checkedIn: true }]
    }
    await card.setProps({ overview: checked })
    expect(card.get('.checkin-cta-btn').text()).toBe('已打卡')
    expect(card.get('.checkin-summary-grid').text()).toContain('3')
    card.unmount()
  })
})
