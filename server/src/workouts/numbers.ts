/** Finding the numbers in a text the AI wrote, so each can be checked against the data it was given. */

const WORDS = ['zero', 'one', 'two', 'three', 'four', 'five', 'six', 'seven', 'eight', 'nine', 'ten', 'eleven', 'twelve', 'thirteen', 'fourteen', 'fifteen', 'sixteen', 'seventeen', 'eighteen', 'nineteen', 'twenty']
const NUMBER = new RegExp(String.raw`\d{1,3}(?:,\d{3})+(?:\.\d+)?|\d+(?:\.\d+)?|\b(?:${WORDS.join('|')})\b`, 'gi')

/** The numbers in a text as values: digits, a thousands separator or trailing .0 do not matter, and zero to twenty may be words. */
export function numbersIn(text: string): number[] {
  return (text.match(NUMBER) ?? []).map((m) => (/^\d/.test(m) ? Number(m.replaceAll(',', '')) : WORDS.indexOf(m.toLowerCase())))
}

/** The numbers of `text` above `free` that are not in `known`, each once. */
export function unknownNumbers(text: string, known: ReadonlySet<number>, free: number): number[] {
  return [...new Set(numbersIn(text).filter((n) => n > free && !known.has(n)))]
}
