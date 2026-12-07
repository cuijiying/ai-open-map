import { AdminUnit } from './types'

export function matchAdminUnits(units: AdminUnit[], names: string[], level?: string) {
  const ids: string[] = []
  const labels: string[] = []
  const missing: string[] = []
  for (const raw of names) {
    const query = raw.trim()
    if (!query) {
      continue
    }
    const folded = query.replace(/(自治州|自治县|市|县|区)$/u, '')
    const found = units.filter((unit) => {
      if (unit.level === 'province') {
        return false
      }
      if (level && level !== 'all' && unit.level !== level) {
        return false
      }
      const bare = unit.name.replace(/(自治州|自治县|市|县|区)$/u, '')
      return unit.name.includes(query) || query.includes(unit.name) || bare.includes(folded) || folded.includes(bare)
    })
    if (found.length === 0) {
      missing.push(query)
      continue
    }
    for (const unit of found.slice(0, 12)) {
      if (!ids.includes(unit.id)) {
        ids.push(unit.id)
        labels.push(unit.name)
      }
    }
  }
  return { ids, labels, missing }
}
