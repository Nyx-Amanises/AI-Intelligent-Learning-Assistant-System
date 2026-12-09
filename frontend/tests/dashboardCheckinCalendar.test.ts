import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import type { DailyCheckinOverview } from '@/api/modules/checkin'
import DashboardCheckinCard from '@/components/dashboard/DashboardCheckinCard.vue'

const overview: DailyCheckinOverview = {
  today: '2027-01-01',
  checkedInToday: false,
  currentStreak: 1,
  longestStreak: 2,
  totalDays: 2,
  milestoneLabel: '初启新程',
  recentDays: Array.from({ length: 14 }, (_, index) => {
    const date = new Date(Date.UTC(2026, 11, 19 + index)).toISOString().slice(0, 10)
    const checkedIn = date === '2026-12-27' || date === '2026-12-31'
    return { date, today: date === '2027-01-01', checkedIn, moodTag: checkedIn ? '整理' : null }
  })
}

const mountCard = () =>
  mount(DashboardCheckinCard, {
    attachTo: document.body,
    props: { loading: false, submitting: false, error: false, overview }
  })

describe('首页打卡周历', () => {
  it('按服务端日期展示跨年的周一至周日，并保留本周之前的历史记录', async () => {
    const card = mountCard()
    const dates = card.findAll('.calendar-grid__dates button')
    expect(dates.map((button) => button.text())).toEqual(['28', '29', '30', '31', '今', '2', '3'])
    expect(dates.filter((button) => button.element.disabled)).toHaveLength(2)
    expect(card.get('.checkin-week-summary').text()).toBe('本周打卡 1 天')
    expect(card.get('#home-checkin-details').isVisible()).toBe(false)

    await dates[3].trigger('click')
    expect(card.get('.checkin-history-day').text()).toContain('2026-12-31 · 已打卡 · 整理')
    expect(card.get('ol').findAll('li')).toHaveLength(14)
    expect(card.get('ol li time[datetime="2026-12-27"]').exists()).toBe(true)
    await card.get('.checkin-history-day button').trigger('click')
    expect(card.get('.checkin-form').isVisible()).toBe(true)
    card.unmount()
  })

  it('能从今日或周统计打开打卡、保存心得，并在提交未成功时保留草稿', async () => {
    const card = mountCard()
    await card.get('.checkin-week-summary').trigger('click')
    await card.get('.checkin-week-summary').trigger('click')
    await card.get('button[aria-current="date"]').trigger('click')
    await card.findAll('[role="radio"]')[1].trigger('click')
    await card.get('input').setValue('整理了本周错题')
    await card.get('form').trigger('submit')
    expect(card.emitted('checkin')?.[0]).toEqual([{ moodTag: '复习', studyNote: '整理了本周错题' }])

    const checked = {
      ...overview,
      checkedInToday: true,
      todayMoodTag: '复习',
      todayStudyNote: '整理了本周错题',
      recentDays: overview.recentDays.map((day) => (day.today ? { ...day, checkedIn: true } : day))
    }
    await card.setProps({ overview: checked })
    expect(card.get('.checkin-done-bar').text()).toContain('今日已打卡')
    expect(card.get('.checkin-week-summary').text()).toBe('本周打卡 2 天')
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
