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

describe('首页月视图学习日历', () => {
  it('按服务端日期展示完整自然月，并支持切换上月查看历史打卡记录', async () => {
    const card = mountCard()
    expect(card.get('.checkin-month-label').text()).toBe('2026年12月')
    expect(card.get('.checkin-card__sub').text()).toContain('本月已打卡 2 天')

    const dates = card.findAll('.calendar-grid__dates button')
    expect(dates).toHaveLength(31)
    expect(dates[0].text()).toBe('1')
    expect(dates[10].text()).toBe('今')
    expect(dates[30].text()).toBe('31')
    expect(dates.filter((button) => button.element.disabled)).toHaveLength(20)
    expect(card.get('#home-checkin-details').isVisible()).toBe(false)

    // 点击本月已打卡日期 12-08
    await dates[7].trigger('click')
    expect(card.get('.checkin-history-day').text()).toContain('2026-12-08 · 已打卡 · 整理')
    expect(card.get('ol').findAll('li')).toHaveLength(14)

    // 切换到上个月（2026年11月）并查看 11-20 的历史打卡记录
    await card.get('button[aria-label="上个月"]').trigger('click')
    expect(card.get('.checkin-month-label').text()).toBe('2026年11月')
    expect(card.get('.checkin-card__sub').text()).toContain('本月已打卡 1 天')
    const novDates = card.findAll('.calendar-grid__dates button')
    expect(novDates).toHaveLength(30)
    await novDates[19].trigger('click')
    expect(card.get('.checkin-history-day').text()).toContain('2026-11-20 · 已打卡 · 专注 · 完成第一章复习')

    // 点击“查看今日打卡”跳回当月并展开今日表单
    await card.get('.checkin-history-day button').trigger('click')
    expect(card.get('.checkin-month-label').text()).toBe('2026年12月')
    expect(card.get('.checkin-form').isVisible()).toBe(true)
    card.unmount()
  })

  it('能从今日或打卡按钮打开打卡、保存心得，并在提交未成功时保留草稿', async () => {
    const card = mountCard()
    await card.get('.checkin-cta-btn').trigger('click')
    expect(card.get('.checkin-form').isVisible()).toBe(true)
    await card.get('.checkin-cta-btn').trigger('click')
    expect(card.get('#home-checkin-details').isVisible()).toBe(false)

    await card.get('button[aria-current="date"]').trigger('click')
    await card.findAll('[role="radio"]')[1].trigger('click')
    await card.get('input').setValue('整理了本周错题')
    await card.get('form').trigger('submit')
    expect(card.emitted('checkin')?.[0]).toEqual([{ moodTag: '复习', studyNote: '整理了本周错题' }])

    const checked: DailyCheckinOverview = {
      ...overview,
      checkedInToday: true,
      todayMoodTag: '复习',
      todayStudyNote: '整理了本周错题',
      recentDays: overview.recentDays.map((day) => (day.today ? { ...day, checkedIn: true } : day)),
      checkinDays: [
        ...(overview.checkinDays || []),
        { date: '2026-12-11', today: true, checkedIn: true, moodTag: '复习', studyNote: '整理了本周错题' }
      ]
    }
    await card.setProps({ overview: checked })
    expect(card.get('.checkin-done-bar').text()).toContain('今日已打卡')
    expect(card.get('.checkin-card__sub').text()).toContain('本月已打卡 3 天')

    await card.get('.checkin-edit-btn').trigger('click')
    await card.get('input').setValue('明天再练一组')
    await card.get('form').trigger('submit')
    await card.setProps({ submitting: true })
    await card.setProps({ submitting: false })
    expect(card.get('input').element.value).toBe('明天再练一组')
    await card.get('form').trigger('submit')
    expect(card.emitted('checkin')?.[2]).toEqual([{ moodTag: '复习', studyNote: '明天再练一组' }])
    await card.setProps({ overview: { ...checked, todayStudyNote: '明天再练一组' } })
    expect(card.get('.checkin-done-bar').text()).toContain('明天再练一组')
    card.unmount()
  })
})
