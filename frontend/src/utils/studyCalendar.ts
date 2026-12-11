/** Monday through Sunday containing the supplied ISO calendar date, independent of the browser's time zone. */
export function calendarWeekDates(today: string): string[] {
  const day = new Date(`${today}T00:00:00Z`)
  day.setUTCDate(day.getUTCDate() - ((day.getUTCDay() + 6) % 7))
  return Array.from({ length: 7 }, () => {
    const date = day.toISOString().slice(0, 10)
    day.setUTCDate(day.getUTCDate() + 1)
    return date
  })
}

/** Monday-aligned full calendar month cells ('' for leading blank slots) for YYYY-MM. */
export function calendarMonthDates(yearMonth: string): string[] {
  const [year, month] = yearMonth.split('-').map(Number)
  const firstDay = new Date(Date.UTC(year, month - 1, 1))
  const leadingBlanks = (firstDay.getUTCDay() + 6) % 7
  const daysInMonth = new Date(Date.UTC(year, month, 0)).getUTCDate()
  return [
    ...Array<string>(leadingBlanks).fill(''),
    ...Array.from({ length: daysInMonth }, (_, index) => `${yearMonth}-${String(index + 1).padStart(2, '0')}`)
  ]
}

/** Shift a YYYY-MM string by delta months using UTC math. */
export function shiftYearMonth(yearMonth: string, delta: number): string {
  const [year, month] = yearMonth.split('-').map(Number)
  const shifted = new Date(Date.UTC(year, month - 1 + delta, 1))
  return `${shifted.getUTCFullYear()}-${String(shifted.getUTCMonth() + 1).padStart(2, '0')}`
}
