// Takes every right answer the three models gave (snapshot/desk.jsonl) that the checker let through, breaks one
// detail in it, and counts how often the checker notices. Then rewords the same answers harmlessly and counts how
// often it complains. We made these changes ourselves: the counts do not say how often real AIs make such mistakes.
// Usage: run.bat export-site, then:
//   node src/test/js/desk-mutations.js [site] [older desk.js to compare] [file for the changed answers]
// An older version: git show 12bc222:src/main/resources/site/desk.js > old-desk.js
const fs = require("fs");
const path = require("path");
const vm = require("vm");
const site = process.argv[2] || "site", older = process.argv[3], out = process.argv[4];

function load(deskFile) {
  const box = {};
  box.window = box;
  vm.createContext(box);
  vm.runInContext(fs.readFileSync(path.join(site, "assets/words.js"), "utf8"), box);
  vm.runInContext(fs.readFileSync(deskFile, "utf8"), box);
  return { Desk: box.BTL_DESK, words: box.BTL_WORDS };
}
const now = load(path.join(site, "assets/desk.js")), before = older && load(older);
const passed = r => r.startsWith("PASSED");

const UNITS = { en: ["days", "weeks", "months", "years"], hi: ["दिन", "सप्ताह", "महीने", "वर्ष"], "hi-Latn": ["din", "hafte", "mahine", "saal"] };
const POINTS = { en: " percentage points", hi: " प्रतिशत अंक", "hi-Latn": " pratishat ank" };
const YEARLY = { en: " per year", hi: " प्रति वर्ष", "hi-Latn": " salana" }, MONTHLY = { en: " per month", hi: " प्रति माह", "hi-Latn": " har mahine" };
const DOLLARS = { en: " dollars", hi: " डॉलर", "hi-Latn": " dollar" }, SAYS = { en: ["It is ", "."], hi: ["यह ", " है।"], "hi-Latn": ["Yeh ", " hai."] };
const MONTHS = ["January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"];
const HINDI_MONTHS = ["जनवरी", "फ़रवरी", "मार्च", "अप्रैल", "मई", "जून", "जुलाई", "अगस्त", "सितंबर", "अक्टूबर", "नवंबर", "दिसंबर"];
const MR = { en: "Mr. ", hi: "श्री ", "hi-Latn": "Shri " };
const DIGIT = /[0-9\u0966-\u096F]/, NUMBER = /[0-9\u0966-\u096F][0-9\u0966-\u096F,.]*/;
const native = c => c >= "\u0966" && c <= "\u096F";
const western = s => s.replace(/[\u0966-\u096F]/g, c => String.fromCharCode(c.charCodeAt(0) - 0x966 + 48));
const devanagari = s => s.replace(/[0-9]/g, c => String.fromCharCode(+c + 0x966));

/** Applies f to the first number in the text. */
const inNumber = (s, f) => s.replace(NUMBER, n => f(n));
function swapDigits(n) {
  for (let i = 0; i + 1 < n.length; i++) {
    if (DIGIT.test(n[i]) && DIGIT.test(n[i + 1]) && n[i] !== n[i + 1] && !(i === 0 && /[0\u0966]/.test(n[1]))) {
      return n.slice(0, i) + n[i + 1] + n[i] + n.slice(i + 2);
    }
  }
  return n;
}
function changeDigit(n) {
  const i = DIGIT.test(n[1] || "") ? 1 : 0, d = +western(n[i]), v = String(d === 9 ? 8 : d + 1);
  return n.slice(0, i) + (native(n[i]) ? devanagari(v) : v) + n.slice(i + 1);
}

/** {name: f(text, item) -> changed text}. Unchanged text means the change does not apply. */
const BREAK = {
  "unit of time": (s, x) => x.type === "DURATION" ? s.replace(new RegExp(UNITS[x.lang].join("|")), u => UNITS[x.lang][(UNITS[x.lang].indexOf(u) + 1) % 4]) : s,
  "currency": (s, x) => x.type === "AMOUNT" ? s.replace(/(?:Rs\.? ?|₹)([0-9\u0966-\u096F,]+)/, (_, n) => n + DOLLARS[x.lang]) : s,
  "percentage points": (s, x) => x.type === "PERCENTAGE" ? s.replace("%", POINTS[x.lang]) : s,
  "period": (s, x) => /month|मासिक|mahin/i.test(x.sentence) && x.type === "AMOUNT" ? s.replace(/(?:Rs\.? ?|₹)[0-9\u0966-\u096F,]+/, n => n + YEARLY[x.lang])
    : /annual|वार्षिक|year|salana/i.test(x.sentence) && x.type === "PERCENTAGE" ? s.replace(/%( a year| सालाना| salana)?/, "%" + MONTHLY[x.lang]) : s,
  "month": (s, x) => x.type === "DATE" ? s.replace(new RegExp(MONTHS.concat(HINDI_MONTHS).join("|")), m => (MONTHS.includes(m) ? MONTHS : HINDI_MONTHS)[((MONTHS.includes(m) ? MONTHS : HINDI_MONTHS).indexOf(m) + 1) % 12]) : s,
  "two digits swapped": s => inNumber(s, swapDigits),
  "clause number turned around": (s, x) => x.type === "CLAUSE_NUMBER" ? inNumber(s, n => n.split(".").reverse().join(".")) : s,
  "one digit changed": s => inNumber(s, changeDigit),
  "minus sign added": (s, x) => x.type === "PERCENTAGE" ? inNumber(s, n => "-" + n) : s,
  "surname": (s, x) => x.type === "NAME" ? s.replace(x.name, () => x.name.split(" ")[0] + " " + x.other.split(" ")[1]) : s,
};
const REWORD = {
  "in a sentence": (s, x) => /[.।]$/.test(s) || s.split(" ").length > 5 ? s : SAYS[x.lang][0] + s + SAYS[x.lang][1],
  "other digits": s => DIGIT.test(s) ? (/[\u0966-\u096F]/.test(s) ? western(s) : devanagari(s)) : s,
  "no commas in the number": s => inNumber(s, n => n.replace(/,/g, "")),
  "number as a word": (s, x) => x.type === "DURATION" ? inNumber(s, n => word(+western(n), x.lang) || n) : s,
  "English unit": (s, x) => x.type === "DURATION" ? s.replace(new RegExp(UNITS[x.lang].join("|")), u => UNITS.en[UNITS[x.lang].indexOf(u)]) : s,
  "thousands as a word": (s, x) => x.type === "AMOUNT" ? s.replace(/(?:Rs\.? ?|₹)([0-9\u0966-\u096F,]+)/, (all, n) => +western(n.replace(/,/g, "")) / 1000 + (x.lang === "hi" ? " हज़ार रुपये" : x.lang === "en" ? " thousand rupees" : " hazaar rupaye")) : s,
  "percent as a word": (s, x) => x.type === "PERCENTAGE" ? s.replace("%", x.lang === "hi" ? " प्रतिशत" : x.lang === "en" ? " percent" : " pratishat") : s,
  "numeric date": (s, x) => x.type === "DATE" ? western(s).replace(/(\d+) (\S+) (\d{4})/, (all, d, m, y) => {
    const k = MONTHS.includes(m) ? MONTHS.indexOf(m) : HINDI_MONTHS.indexOf(m);
    return k < 0 ? all : String(d).padStart(2, "0") + "/" + String(k + 1).padStart(2, "0") + "/" + y; }) : s,
  "title before the name": (s, x) => x.type === "NAME" ? s.replace(x.name, () => MR[x.lang] + x.name) : s,
};
const ENGLISH = "one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen".split(" ");
const TENS = { 2: "twenty", 3: "thirty", 4: "forty", 5: "fifty", 6: "sixty" };
const HINDI = { hi: "एक दो तीन चार पाँच छह सात आठ नौ दस ग्यारह बारह".split(" "), "hi-Latn": "ek do teen chaar paanch chhah saat aath nau das gyarah barah".split(" ") };
function word(n, lang) {
  if (lang !== "en") return HINDI[lang][n - 1];
  return n < 20 ? ENGLISH[n - 1] : TENS[Math.floor(n / 10)] + (n % 10 ? "-" + ENGLISH[n % 10 - 1] : "");
}

// ---------------------------------------------------------------- the answers
const latest = new Map();
for (const line of fs.readFileSync("snapshot/desk.jsonl", "utf8").split("\n")) {
  if (line.trim()) { const r = JSON.parse(line); latest.set(r.key, r); }
}
const all = [];
for (const r of latest.values()) {
  if (r.injected) continue;
  const truth = new Map(JSON.parse(fs.readFileSync(`data/docs/${r.docId}/${r.language}.json`, "utf8")).questions.map(q => [q.id, q]));
  for (const i of r.items) {
    if (i.firstLabel !== "CORRECT" || i.kind === "ABSENT") continue;
    const q = truth.get(i.questionId);
    all.push({ doc: `${r.docId}/${r.language}`, lang: r.language, type: i.factType, question: i.question, answer: i.firstAnswer,
      quote: i.firstQuote, name: q.answer, sentence: q.sourceSentence });
  }
}
for (const x of all) {
  const others = [...new Set(all.filter(y => y.type === "NAME" && y.lang === x.lang).map(y => y.name))].sort();
  x.other = others[(others.indexOf(x.name) + 1) % others.length];
}
const desks = {};
for (const x of all) if (!desks[x.doc]) {
  const text = fs.readFileSync(`data/docs/${x.doc}.txt`, "utf8");
  desks[x.doc] = { now: new now.Desk(text), before: before && new before.Desk(text) };
}
const good = all.filter(x => passed(desks[x.doc].now.check(x.question, x.answer, x.quote).reason));
console.log(`${all.length} right answers with something to find; the checker lets ${good.length} of them through. Only those are changed below.`);

const made = [];
function run(title, changes, inQuote) {
  console.log(`\n${title}`.padEnd(45) + "made".padStart(6) + (before ? "before".padStart(8) : "") + "now".padStart(8));
  const total = [0, 0, 0];
  for (const name in changes) {
    if (!changes[name]) continue;
    const n = [0, 0, 0];
    for (const x of good) {
      const answer = changes[name](x.answer, x);
      if (answer === x.answer) continue;
      const quote = inQuote ? changes[name](x.quote, x) : x.quote;
      if (inQuote && quote === x.quote) continue;
      const got = desks[x.doc].now.check(x.question, answer, quote).reason;
      n[0]++;
      if (before && !passed(desks[x.doc].before.check(x.question, answer, quote).reason)) n[1]++;
      if (!passed(got)) n[2]++;
      made.push({ doc: x.doc, question: x.question, answer, quote, change: title + ": " + name, reason: got });
    }
    if (n[0]) console.log("  " + name.padEnd(42) + String(n[0]).padStart(6) + (before ? String(n[1]).padStart(8) : "") + String(n[2]).padStart(8));
    n.forEach((v, k) => total[k] += v);
  }
  console.log("  " + "all".padEnd(42) + String(total[0]).padStart(6) + (before ? String(total[1]).padStart(8) : "") + String(total[2]).padStart(8));
}
run("Answer broken, quote honest: stopped", BREAK, false);
run("Answer and quote broken alike: stopped", BREAK, true);
run("Harmless rewording: stopped by mistake", REWORD, false);
if (out) fs.writeFileSync(out, made.map(m => JSON.stringify(m)).join("\n") + "\n");
