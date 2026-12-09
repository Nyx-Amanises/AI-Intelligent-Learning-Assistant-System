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
