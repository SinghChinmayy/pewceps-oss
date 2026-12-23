/** Lowercase, NFKC, Latin accents and Devanagari nuktas dropped, punctuation as spaces. Vowel signs stay: तूर is not तर. */
export function normalize(name: string): string {
  return name
    .toLowerCase()
    .normalize('NFKC')
    .replace(/[\u200c\u200d]/g, '')
    .normalize('NFD')
    // U+0300-036F are Latin accents; U+093C is the nukta (so ड़ and ड match, and so do ज़ and ज).
    .replace(/[\u0300-\u036f\u093c]/g, '')
    .normalize('NFC')
    // Letters, digits and combining marks (vowel signs) stay; everything else separates words.
    .replace(/[^\p{L}\p{N}\p{M}]+/gu, ' ')
    .trim()
}

interface Group {
  canonical: string
  /** The phrase to search USDA with. */
  english: string
  names: string[]
}

// Whole words or phrases only, so 'dal' alone is in no group and 'gobi' inside 'patta gobi' belongs to the cabbage.
// Roti is not atta (a dough is not its flour). `english` names the same food or finds nothing: USDA's plain
// millet is not ragi, and a near miss would look like a match. Names are matched after normalize(), so spell them any way.
const GROUPS: Group[] = [
  { canonical: 'toor dal', english: 'pigeon peas', names: ['toor', 'tur', 'arhar', 'toor dal', 'tur dal', 'arhar dal', 'toovar dal', 'tuvar dal', 'pigeon pea', 'pigeon peas', 'red gram', 'तूर', 'तुअर', 'अरहर', 'तूर दाल', 'तुअर दाल', 'अरहर दाल'] },
  { canonical: 'moong', english: 'mung beans', names: ['moong', 'mung', 'moong dal', 'mung dal', 'green gram', 'mung bean', 'mung beans', 'मूंग', 'मूँग', 'मूंग दाल', 'मूँग दाल'] },
  { canonical: 'urad', english: 'mungo beans', names: ['urad', 'udad', 'urad dal', 'black gram', 'उड़द', 'उरद', 'उड़द दाल'] },
  { canonical: 'chana', english: 'chickpeas', names: ['chana', 'channa', 'chickpea', 'chickpeas', 'garbanzo', 'garbanzo beans', 'chana dal', 'kala chana', 'kabuli chana', 'चना', 'चना दाल', 'काला चना'] },
  { canonical: 'masoor', english: 'lentils', names: ['masoor', 'masoor dal', 'red lentil', 'red lentils', 'lentil', 'lentils', 'मसूर', 'मसूर दाल'] },
  { canonical: 'rajma', english: 'kidney beans', names: ['rajma', 'rajmah', 'kidney bean', 'kidney beans', 'राजमा'] },
  { canonical: 'chole', english: 'chole', names: ['chole', 'chhole', 'chana masala', 'safed channa curry', 'chickpeas curry', 'छोले'] },
  { canonical: 'besan', english: 'chickpea flour', names: ['besan', 'gram flour', 'chickpea flour', 'बेसन'] },
  { canonical: 'atta', english: 'whole wheat flour', names: ['atta', 'aata', 'wheat flour', 'whole wheat flour', 'gehu ka atta', 'आटा', 'गेहूं का आटा', 'गेहूँ का आटा'] },
  { canonical: 'maida', english: 'all purpose flour', names: ['maida', 'refined flour', 'all purpose flour', 'मैदा'] },
  { canonical: 'sooji', english: 'semolina', names: ['sooji', 'suji', 'rava', 'rawa', 'semolina', 'सूजी', 'रवा'] },
  { canonical: 'poha', english: 'rice flakes', names: ['poha', 'pohe', 'flattened rice', 'beaten rice', 'rice flakes', 'पोहा'] },
  { canonical: 'roti', english: 'roti', names: ['roti', 'rotis', 'chapati', 'chapatti', 'chapathi', 'phulka', 'रोटी', 'चपाती', 'फुलका'] },
  { canonical: 'paratha', english: 'paratha', names: ['paratha', 'parantha', 'पराठा', 'परांठा'] },
  { canonical: 'rice', english: 'rice', names: ['rice', 'chawal', 'bhat', 'चावल', 'भात'] },
  { canonical: 'jeera rice', english: 'rice', names: ['jeera rice', 'zeera rice', 'jeera pulao', 'zeera pulao', 'cumin pulao', 'जीरा राइस'] },
  { canonical: 'idli', english: 'idli', names: ['idli', 'idly', 'इडली'] },
  { canonical: 'dosa', english: 'dosa', names: ['dosa', 'dosai', 'plain dosa', 'डोसा'] },
  { canonical: 'sambar', english: 'sambar', names: ['sambar', 'sambhar', 'सांभर', 'सांबर'] },
  { canonical: 'paneer', english: 'paneer', names: ['paneer', 'panir', 'पनीर'] },
  { canonical: 'curd', english: 'yogurt', names: ['curd', 'dahi', 'yogurt', 'yoghurt', 'plain yogurt', 'दही'] },
  { canonical: 'chaas', english: 'buttermilk', names: ['chaas', 'chaach', 'chhaas', 'buttermilk', 'butter milk', 'mattha', 'छाछ', 'छास', 'मट्ठा'] },
  { canonical: 'lassi', english: 'lassi', names: ['lassi', 'लस्सी'] },
  { canonical: 'ghee', english: 'ghee', names: ['ghee', 'clarified butter', 'घी'] },
  { canonical: 'milk', english: 'milk', names: ['milk', 'doodh', 'dudh', 'दूध'] },
  { canonical: 'chai', english: 'chai', names: ['chai', 'chaay', 'chay', 'garam chai', 'masala chai', 'cutting chai', 'चाय'] },
  { canonical: 'aloo', english: 'potatoes', names: ['aloo', 'alu', 'aalu', 'potato', 'potatoes', 'आलू'] },
  { canonical: 'pyaz', english: 'onions', names: ['pyaz', 'pyaaz', 'piyaz', 'onion', 'onions', 'kanda', 'प्याज'] },
  { canonical: 'tamatar', english: 'tomatoes', names: ['tamatar', 'tomato', 'tomatoes', 'टमाटर'] },
  { canonical: 'bhindi', english: 'okra', names: ['bhindi', 'okra', 'ladies finger', 'lady finger', 'ladyfinger', 'भिंडी'] },
  { canonical: 'baingan', english: 'eggplant', names: ['baingan', 'brinjal', 'eggplant', 'aubergine', 'बैंगन'] },
  { canonical: 'palak', english: 'spinach', names: ['palak', 'spinach', 'पालक'] },
  { canonical: 'gobi', english: 'cauliflower', names: ['gobi', 'gobhi', 'phool gobi', 'phoolgobi', 'cauliflower', 'फूलगोभी', 'फूल गोभी', 'गोभी'] },
  { canonical: 'patta gobi', english: 'cabbage', names: ['patta gobi', 'patta gobhi', 'pattagobi', 'band gobi', 'bandh gobi', 'cabbage', 'पत्ता गोभी', 'पत्तागोभी', 'बंद गोभी'] },
  { canonical: 'gajar', english: 'carrots', names: ['gajar', 'carrot', 'carrots', 'गाजर'] },
  { canonical: 'matar', english: 'green peas', names: ['matar', 'mutter', 'peas', 'green pea', 'green peas', 'मटर'] },
  { canonical: 'lauki', english: 'calabash', names: ['lauki', 'louki', 'dudhi', 'ghia', 'bottle gourd', 'लौकी', 'दूधी', 'घिया'] },
  { canonical: 'karela', english: 'bitter melon', names: ['karela', 'bitter gourd', 'bitter melon', 'करेला'] },
  { canonical: 'methi', english: 'fenugreek leaves', names: ['methi', 'methi leaves', 'fenugreek leaves', 'मेथी'] },
  { canonical: 'methi seeds', english: 'fenugreek seed', names: ['methi seeds', 'methi seed', 'methi dana', 'fenugreek seed', 'fenugreek seeds', 'मेथी दाना'] },
  { canonical: 'adrak', english: 'ginger', names: ['adrak', 'ginger', 'अदरक', 'अदरख'] },
  { canonical: 'lahsun', english: 'garlic', names: ['lahsun', 'lasun', 'lehsun', 'garlic', 'लहसुन'] },
  { canonical: 'haldi', english: 'turmeric', names: ['haldi', 'turmeric', 'हल्दी'] },
  { canonical: 'jeera', english: 'cumin seed', names: ['jeera', 'zeera', 'cumin', 'cumin seed', 'cumin seeds', 'जीरा'] },
  { canonical: 'egg', english: 'egg', names: ['egg', 'eggs', 'anda', 'ande', 'अंडा', 'अंडे'] },
  { canonical: 'chicken', english: 'chicken', names: ['chicken', 'murgh', 'murga', 'murgi', 'चिकन', 'मुर्गा', 'मुर्गी'] },
  { canonical: 'mutton', english: 'goat meat', names: ['mutton', 'goat meat', 'gosht', 'bakra', 'मटन', 'गोश्त'] },
  { canonical: 'fish', english: 'fish', names: ['fish', 'machli', 'machhli', 'मछली'] },
  { canonical: 'banana', english: 'bananas', names: ['banana', 'bananas', 'kela', 'केला'] },
  { canonical: 'apple', english: 'apples', names: ['apple', 'apples', 'seb', 'saib', 'सेब'] },
  { canonical: 'mango', english: 'mangos', names: ['mango', 'mangos', 'mangoes', 'aam', 'आम'] },
  { canonical: 'papaya', english: 'papayas', names: ['papaya', 'papita', 'पपीता'] },
  { canonical: 'jaggery', english: 'jaggery', names: ['jaggery', 'gud', 'gur', 'गुड़', 'गुड'] },
  { canonical: 'sugar', english: 'sugars granulated', names: ['sugar', 'cheeni', 'chini', 'shakkar', 'चीनी', 'शक्कर'] },
  { canonical: 'oil', english: 'vegetable oil', names: ['oil', 'tel', 'cooking oil', 'तेल'] },
  { canonical: 'peanut', english: 'peanuts', names: ['peanut', 'peanuts', 'moongphali', 'mungfali', 'moongfali', 'groundnut', 'groundnuts', 'मूंगफली', 'मूँगफली'] },
  { canonical: 'almond', english: 'almonds', names: ['almond', 'almonds', 'badam', 'बादाम'] },
  { canonical: 'cashew', english: 'cashew nuts', names: ['cashew', 'cashews', 'kaju', 'काजू'] },
  { canonical: 'khichdi', english: 'khichdi', names: ['khichdi', 'khichri', 'khichadi', 'खिचड़ी'] },
  { canonical: 'upma', english: 'upma', names: ['upma', 'uppuma', 'उपमा'] },
  { canonical: 'bajra', english: 'pearl millet', names: ['bajra', 'bajri', 'pearl millet', 'बाजरा'] },
  { canonical: 'jowar', english: 'sorghum', names: ['jowar', 'jwari', 'sorghum', 'ज्वार'] },
  { canonical: 'ragi', english: 'finger millet', names: ['ragi', 'nachni', 'finger millet', 'रागी', 'नाचनी'] },
]

const PHRASES = new Map<string, Group>()
let longest = 1
for (const g of GROUPS) {
  for (const n of [g.canonical, ...g.names]) {
    const phrase = normalize(n)
    const seen = PHRASES.get(phrase)
    if (seen && seen !== g) throw new Error(`'${phrase}' names both ${seen.canonical} and ${g.canonical}`)
    PHRASES.set(phrase, g)
    longest = Math.max(longest, phrase.split(' ').length)
  }
}

/** One left-to-right pass, longest phrase first, so a replacement is never matched again. */
function replace(name: string, pick: (g: Group) => string): string {
  const words = normalize(name).split(' ').filter(Boolean)
  const out: string[] = []
  for (let i = 0; i < words.length; ) {
    let n = Math.min(longest, words.length - i)
    for (; n > 1 && !PHRASES.has(words.slice(i, i + n).join(' ')); n--);
    const group = PHRASES.get(words.slice(i, i + n).join(' '))
    out.push(group ? pick(group) : words[i]!)
    i += group ? n : 1
  }
  return out.join(' ')
}

/** The one name every spelling of a food shares: 'arhar dal' and 'तूर' are both 'toor dal'. */
export const canonical = (name: string) => replace(name, (g) => g.canonical)

/** The phrase to search USDA with; words no group knows are kept. */
export const english = (name: string) => replace(name, (g) => g.english)
