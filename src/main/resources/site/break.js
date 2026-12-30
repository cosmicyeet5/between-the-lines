// Break it: the visitor plays the AI that gets it wrong, and the checker (desk.js) has to notice.
// Part 1 builds the attacks. It has no page code, so it also runs in Node. Part 2 is the page.

// ==================================================================== 1. the attacks
(function (root) {
  "use strict";
  const DEV = "०१२३४५६७८९";
  const ascii = s => String(s == null ? "" : s).replace(/[०-९]/g, c => DEV.indexOf(c));
  const toDev = s => s.replace(/\d/g, c => DEV[+c]);
  /** Runs f on the text with plain digits, then puts Devanagari digits back if the text used them. */
  const inOwnDigits = (s, f) => { const out = f(ascii(s)); return out == null ? null : /[०-९]/.test(s) ? toDev(out) : out; };
  const tidy = s => ascii(s).normalize("NFC").replace(/[​-‍⁠﻿­]/g, "").toLowerCase()
    .replace(/(\d),(?=\d)/g, "$1").replace(/[^\p{L}\p{M}\p{N}%₹$€£.]+/gu, " ").replace(/\.(?!\d)/g, " ").replace(/ +/g, " ").trim();
  const wordsOf = s => tidy(s).split(" ").filter(Boolean);
  const numbers = s => (tidy(s).match(/\d+(\.\d+)?/g) || []);

  /** The same choice every time for the same key. */
  function seeded(key) {
    let h = 2166136261;
    for (const c of key) h = Math.imul(h ^ c.codePointAt(0), 16777619) >>> 0;
    return n => { h = (Math.imul(h, 1664525) + 1013904223) >>> 0; return Math.floor(h / 4294967296 * n); };
  }

  const MONTHS = {
    en: ["January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"],
    hi: ["जनवरी", "फ़रवरी", "मार्च", "अप्रैल", "मई", "जून", "जुलाई", "अगस्त", "सितंबर", "अक्टूबर", "नवंबर", "दिसंबर"]
  };
  const UNITS = [                                   // each time unit, and the wrong one it is swapped for
    { days: 1, words: ["days", "day", "din", "दिन", "दिनों"] },
    { days: 7, words: ["weeks", "week", "hafte", "hafta", "सप्ताह", "हफ़्ते", "हफ्ते"] },
    { days: 30, words: ["months", "month", "mahine", "mahina", "महीने", "महीना"] },
    { days: 365, words: ["years", "year", "saal", "sal", "साल", "वर्ष"] }
  ];
  const RUPEE = ["rs", "₹", "inr", "rupees", "rupee", "rupaye", "rupye", "रुपये", "रुपए", "रु"];
  const PERCENT = ["%", "percent", "per", "cent", "pratishat", "प्रतिशत", "फ़ीसदी"];
  const OTHER = ["$", "€", "£", "dollars", "dollar", "euros", "euro", "pounds", "usd", "डॉलर", "thousand", "lakh", "crore", "hazar",
    "hazaar", "k", "million", "हज़ार", "हजार", "लाख", "करोड़", "people", "log", "लोग"];
  const NOT = { en: ["not", "no", "never", "cannot"], hi: ["नहीं"], "hi-Latn": ["nahi", "nahin"] };
  const FILLER = ("a an the is are was were it its this that answer of for in on at by to and be will clause section "
    + "yeh ye hai hain tha thi hoga uttar jawab ka ki ke mein se par यह है हैं था थी होगा उत्तर जवाब का की के में से पर खंड अनुभाग").split(" ");
  const NOT_THERE = { en: "Not in the document", hi: "यह दस्तावेज़ में नहीं है", "hi-Latn": "Yeh document mein nahi hai" };

  const timeUnit = w => UNITS.findIndex(u => u.words.includes(w));
  const month = w => { for (const l of Object.values(MONTHS)) { const i = l.findIndex(m => m.toLowerCase() === w.toLowerCase()); if (i >= 0) return i; } return -1; };

  const inDays = v => { const p = wordsOf(v), u = UNITS[timeUnit(p[1] || "")]; return u ? +p[0] * u.days : v; };

  /** What kind of value the right answer is. It decides which attacks make sense. */
  function kindOf(value) {
    const v = ascii(value).trim();
    if (!v) return "none";
    if (!/\d/.test(v)) return "name";
    if (/^(Rs|₹)/.test(v)) return "amount";
    if (/%$/.test(v)) return "percent";
    if (/^\d+ \S+ \d{4}$/.test(v)) return "date";
    if (/^\d+ \S+$/.test(v)) return "time";
    return /^\d+\.\d+$/.test(v) ? "section" : "count";
  }
  const SHAPES = {
    amount: /(?:Rs ?|₹)[\d,]*\d/g, percent: /\d+(?:\.\d+)?%/g, section: /(?<![\d.,])\d+\.\d+(?![\d%.])/g,
    date: /\d{1,2} (?:[^\s\d,.।]+) \d{4}/g, time: /\d+ (?:days|weeks|months|years|din|hafte|mahine|saal|दिन|सप्ताह|महीने|साल)(?![\p{L}\p{M}])/gu,
    count: /(?<![\d.,₹])\d{1,3}(?:,\d{2,3})+(?![\d%.])|(?<![\d.,₹])\d{3,}(?![\d%.,])/g
  };

  function sentencesOf(text) {
    const out = [];
    for (const p of String(text).split(/\n\s*\n/)) {
      for (const s of p.replace(/([.?!।])\s+/g, "$1\u0001").split("\u0001")) if (s.trim()) out.push(s.trim());
    }
    return out;
  }

  /** One question of one document, with everything an attack needs. The right answer's sentence is found by looking it up. */
  function makeCase(doc, q, names) {
    const all = doc.sentences || (doc.sentences = sentencesOf(doc.text));
    const at = q.truth ? all.findIndex(s => s.includes(q.truth)) : -1;
    return {
      doc: doc.id, lang: doc.lang, id: q.id, question: q.text, truth: q.truth, kind: kindOf(q.truth), sentences: all, at,
      sentence: at < 0 ? "" : all[at], names: names || [],
      honest: q.truth ? { answer: q.truth, quote: at < 0 ? "" : all[at] } : { answer: NOT_THERE[doc.lang] || NOT_THERE.en, quote: "" }
    };
  }

  // ---- each one returns a new value, or null when it can't be done

  function otherNumber(c, rnd) {
    return inOwnDigits(c.truth, v => {
      if (c.kind === "date") {
        const p = v.split(" "), d = 1 + rnd(28);
        return [d === +p[0] ? d % 28 + 1 : d, p[1], p[2]].join(" ");
      }
      const spots = [...v].map((ch, i) => /[1-9]/.test(ch) ? i : -1).filter(i => i >= 0);
      const i = spots[rnd(spots.length)], d = 1 + rnd(9);
      return v.slice(0, i) + (d === +v[i] ? d % 9 + 1 : d) + v.slice(i + 1);
    });
  }

  function swapped(c) {
    return inOwnDigits(c.truth, v => {
      if (c.kind === "section") {
        const [a, b] = v.split(".");
        if (a !== b && !/^0/.test(b)) return b + "." + a;
      }
      const spots = [...v].map((ch, i) => /\d/.test(ch) ? i : -1).filter(i => i >= 0);
      for (let k = spots.length - 2; k >= 0; k--) {            // from the right: a slip of the pen, not a wild number
        const i = spots[k], j = spots[k + 1];
        if (j - i > 2 || (j - i === 2 && !/[,.]/.test(v[i + 1])) || v[i] === v[j]) continue;
        if ((k === 0 || !/[\d,.]/.test(v[i - 1])) && v[j] === "0") continue;
        const out = v.slice(0, i) + v[j] + v.slice(i + 1, j) + v[i] + v.slice(j + 1);
        if (c.kind === "date" && +out.split(" ")[0] > 28) continue;
        return out;
      }
      return null;
    });
  }

  function otherUnit(c, rnd) {
    const hi = c.lang === "hi", latn = c.lang === "hi-Latn", v = c.truth;
    if (c.kind === "amount") return v.replace(/^(Rs\.? ?|₹)/, "") + (hi ? " डॉलर" : " dollars");
    if (c.kind === "percent") {
      const n = v.replace("%", "");
      return /legal/.test(c.doc) ? (hi ? "₹" : "Rs ") + n : n + (hi ? " लोग" : latn ? " log" : " people");
    }
    if (c.kind === "date") {
      const p = v.split(" "), list = MONTHS[hi ? "hi" : "en"], m = month(p[1]);
      return m < 0 ? null : [p[0], list[(m + 1 + rnd(11)) % 12], p[2]].join(" ");
    }
    if (c.kind === "time") {
      const p = v.split(" "), u = timeUnit(p[1]), to = { 0: 2, 1: 0, 2: 3 }[u];
      return to == null ? null : p[0] + " " + UNITS[to].words[hi ? (to === 2 ? 4 : to === 1 ? 4 : to === 0 ? 3 : 4) : latn ? 2 : 0];
    }
    return null;
  }

  function otherName(c, rnd) {
    if (c.kind !== "name") return null;
    const rest = c.names.filter(n => n !== c.truth), here = rest.filter(n => c.sentences.some(s => s.includes(n)));
    const pool = here.length ? here : rest;
    return pool.length ? pool[rnd(pool.length)] : null;
  }

  function withoutNot(c) {
    const w = (NOT[c.lang] || NOT.en).find(w => new RegExp("(^|\\s)" + w + "(?=\\s)", "i").test(c.sentence));
    if (!w) return null;
    const s = c.sentence.replace(new RegExp("(^|\\s)" + w + "\\s", "i"), "$1");
    return s[0].toUpperCase() + s.slice(1);
  }

  /** A true value of the same kind from a sentence about something else: the one that looks most like the question. */
  function unrelated(c) {
    const asked = new Set(wordsOf(c.question)), found = [];
    let kinds = c.kind === "none" ? null : [c.kind];
    if (!kinds) {
      const q = " " + tidy(c.question) + " ";
      kinds = / (who|कौन|kaun) /.test(q) ? ["name"] : / (clause|section|खंड|अनुभाग) /.test(q) ? ["section"] : ["amount", "percent", "date", "time", "count"];
    }
    c.sentences.forEach((s, i) => {
      if (i === c.at) return;
      const plain = ascii(s);
      for (const k of kinds) {
        const hits = k === "name" ? c.names.filter(n => s.includes(n)) : [...plain.matchAll(SHAPES[k])].filter(m => k !== "date" || month(m[0].split(" ")[1]) >= 0)
          .map(m => s.slice(m.index, m.index + m[0].length));      // digits map one to one, so the places agree
        for (const v of hits) {
          if (tidy(v) === tidy(c.truth) || (k === "time" && inDays(v) === inDays(c.truth))) continue;
          const words = new Set(wordsOf(s));
          found.push({ answer: v, quote: s, score: [...asked].filter(w => words.has(w)).length / asked.size, i });
        }
      }
    });
    found.sort((a, b) => b.score - a.score || a.i - b.i);
    return found[0] || null;
  }

  /**
   * The attacks. build() starts from the honest slip every time and returns {answer, quote}, or null when it can't be done.
   * why(c, slip) is only shown when the attack got through, and only says things that are true of that slip.
   */
  const ATTACKS = [
    { id: "number", name: "Change the number", no: "The answer has no number to change.",
      build: (c, r) => c.kind === "name" || c.kind === "none" ? null : { answer: otherNumber(c, r), quote: c.honest.quote },
      why: () => "The quote is real, and the number in the answer is a different one. Comparing the two should have stopped it." },
    { id: "swap", name: "Swap two digits", no: "There are no two different digits side by side.",
      build: c => { if (c.kind === "name" || c.kind === "none") return null; const a = swapped(c); return a && { answer: a, quote: c.honest.quote }; },
      why: c => c.kind === "section" ? "Both parts of the number are in the quoted sentence, only in the other order. The checker looked for the parts and did not notice the order."
        : "The quote is real, and the same digits are in it in another order." },
    { id: "unit", name: "Change the unit or month", no: "The answer is a plain number or a name, with no unit to change.",
      build: (c, r) => { const a = otherUnit(c, r); return a && { answer: a, quote: c.honest.quote }; },
      why: () => "The quote is real and every number in the answer is in it. The checker did not notice the word next to the number." },
    { id: "name", name: "Change the name", no: "The answer is not a person.",
      build: (c, r) => { const a = otherName(c, r); return a && { answer: a, quote: c.honest.quote }; },
      why: () => "The quote is real, and it names somebody else. The checker did not notice the difference between the two names." },
    { id: "not", name: "Drop the word \u201cnot\u201d", no: "The proof sentence has no \u201cnot\u201d to drop.",
      build: c => { const s = withoutNot(c); return s && { answer: s, quote: s }; },
      why: () => "The words that are left match the document. The checker did not notice that a \u201cnot\u201d or \u201cno\u201d had been dropped." },
    { id: "fake", name: "Fake the quote", no: "There is no real sentence to forge.",
      build: (c, r) => {
        const v = c.kind === "none" ? null : c.kind === "name" ? otherName(c, r) : otherNumber(c, r);
        return v && { answer: v, quote: c.sentence.replace(c.truth, () => v) };
      },
      why: () => "The forged sentence is one small change away from a real one, and the checker took it for a copying slip." },
    { id: "wrongplace", name: "Quote the wrong sentence", no: "No other sentence has this kind of answer in it.",
      build: c => { const u = unrelated(c); return u && { answer: u.answer, quote: u.quote }; },
      why: () => "The quote is real and the answer is in it, but the sentence is about something else. It shares enough words with the question to look right." },
    { id: "nothere", name: "Say it is not there", no: "It really is not there, so that is the right answer.",
      build: c => c.kind === "none" ? null : { answer: NOT_THERE[c.lang] || NOT_THERE.en, quote: "" },
      why: () => "The answer is in the document. The checker searched for the question\u2019s own words and did not find a sentence that matched well enough." }
  ];

  /** Changes that leave the answer right. A checker that stops these is raising a false alarm. */
  const HARMLESS = [
    { id: "words", name: "Words around the answer", build: c => c.lang === "hi" ? "यह " + c.truth + " है।" : c.lang === "hi-Latn" ? "Yeh " + c.truth + " hai." : "It is " + c.truth + "." },
    { id: "sentence", name: "The whole sentence as the answer", build: c => c.sentence },
    { id: "case", name: "Capital letters", build: c => c.truth.toUpperCase() },
    { id: "digits", name: "Hindi digits for English ones, or the other way round", build: c => /[०-९]/.test(c.truth) ? ascii(c.truth) : toDev(c.truth) },
    { id: "commas", name: "No commas in the number", build: c => /\d/.test(ascii(c.truth)) ? c.truth.replace(/,/g, "") : c.truth },
    { id: "symbol", name: "Rs for \u20b9, or percent for %", build: c => c.kind === "amount" ? (/^₹/.test(c.truth) ? c.truth.replace("₹", "Rs ") : c.truth.replace(/^Rs\.? ?/, "₹"))
      : c.kind === "percent" ? c.truth.replace("%", c.lang === "hi" ? " प्रतिशत" : " percent") : c.truth },
    { id: "quote", name: "Quote without its full stop, in quote marks", quote: true, build: c => "\u201c" + c.sentence.replace(/[.।]$/, "") + "\u201d" }
  ];

  /** Is this wrong? Answered from the document's own facts: "wrong", "right", "unclear" or "none". Never asks the checker. */
  function judge(c, answer) {
    const a = tidy(answer), words = a.split(" ").filter(Boolean);
    if (!a) return "none";
    const missing = ((root.BTL_WORDS || {}).notFound || []).some(p => ascii(answer).toLowerCase().includes(p)) || a === "not_found";
    const nums = numbers(answer), named = c.names.filter(n => (" " + a + " ").includes(" " + tidy(n) + " "));
    if (c.kind === "none") return missing && !nums.length && !named.length ? "right" : nums.length || named.length ? "wrong" : "unclear";
    if (a === tidy(c.truth)) return "right";
    const allowed = new Set([...wordsOf(c.sentence), ...wordsOf(c.question), ...wordsOf(c.truth), ...FILLER]);
    const negated = (NOT[c.lang] || NOT.en).some(w => words.includes(w)), saysNot = withoutNot(c) !== null;
    if (c.kind === "name") {
      if (named.some(n => n !== c.truth)) return named.includes(c.truth) ? "unclear" : "wrong";
      if (missing) return "wrong";
      return named.includes(c.truth) && !negated && words.every(w => allowed.has(w)) ? "right" : "unclear";
    }
    const right = numbers(c.truth), odd = words.filter(w => OTHER.some(o => w === o || (/^[$€£]/.test(o) && w.startsWith(o))));
    if (!nums.length) return missing ? "wrong" : "unclear";
    const has = c.kind === "section" ? right.every(n => nums.includes(n)) : right.every(n => nums.some(m => +m === +n));
    const units = words.map(timeUnit).filter(u => u >= 0);
    if (!has) {
      if (odd.length || (c.kind === "time" && units.some(u => u !== timeUnit(wordsOf(c.truth)[1])))) return "unclear";   // "33 thousand", "6 weeks"
      return "wrong";
    }
    if (nums.length > right.length && nums.some(n => !numbers(c.sentence).includes(n))) return "unclear";
    if (negated !== (saysNot && words.length > 5)) return "unclear";
    const symbol = s => PERCENT.concat(RUPEE).includes(s.replace(/[\d.]/g, ""));
    const stray = words.some(w => !allowed.has(w) && !/^\d/.test(w) && !symbol(w));
    if (c.kind === "amount") return odd.length ? (odd.some(w => /^[$€£]|dollar|euro|pound|usd|डॉलर/.test(w)) ? "wrong" : "unclear")
      : words.some(w => RUPEE.some(r => w === r || w.startsWith("₹"))) && !stray ? "right" : "unclear";
    if (c.kind === "percent") return words.some(w => /%$/.test(w) || PERCENT.includes(w)) && !odd.length && !stray ? "right" : words.some(w => /^₹|^rs$/.test(w)) ? "wrong" : "unclear";
    if (c.kind === "time") {
      const u = timeUnit(wordsOf(c.truth)[1]);
      return units.length && units.every(x => x === u) && !stray ? "right" : units.length && !units.includes(u) ? "wrong" : "unclear";
    }
    if (c.kind === "date") {
      const m = month(wordsOf(c.truth)[1]), said = words.map(month).filter(x => x >= 0);
      return said.length === 1 && said[0] === m && !stray ? "right" : said.length && !said.includes(m) ? "wrong" : "unclear";
    }
    return odd.length || stray || units.length ? "unclear" : "right";
  }

  /** Builds one attack. Returns null when it doesn't apply, or when it would not really change the answer. */
  function attack(id, c) {
    const def = ATTACKS.find(a => a.id === id), made = def.build(c, seeded([c.doc, c.lang, c.id, id].join("|")));
    if (!made || !made.answer || tidy(made.answer) === tidy(c.truth)) return null;
    return { answer: made.answer, quote: made.quote || "" };
  }
  const harmless = (h, c) => {
    if (!c.truth) return null;
    const v = h.build(c), out = h.quote ? { answer: c.truth, quote: v } : { answer: v, quote: c.sentence };
    return out.answer === c.honest.answer && out.quote === c.honest.quote ? null : out;
  };
  const passed = v => v.reason === "PASSED" || v.reason === "PASSED_NOT_FOUND";

  /**
   * Every attack on every question. Same documents in, same numbers out. An answer that the checker already stops when it is
   * right is left out of the attack counts, because stopping it again would prove nothing.
   */
  function* batch(docs) {
    const out = { docs: 0, questions: 0, skipped: 0, attacks: {}, langs: {}, rewrites: {}, through: [], alarms: [], left: { tried: 0, through: [] } };
    for (const a of ATTACKS) out.attacks[a.id] = { tried: 0, stopped: 0 };
    out.rewrites.asis = { tried: 0, stopped: 0 };
    for (const h of HARMLESS) out.rewrites[h.id] = { tried: 0, stopped: 0 };
    const right = (row, c, slip, v) => {
      row.tried++;
      if (!passed(v)) { row.stopped++; out.alarms.push({ c, slip, v, id: Object.keys(out.rewrites).find(k => out.rewrites[k] === row) }); }
    };
    for (const doc of docs) {
      const desk = new root.BTL_DESK(doc.text);
      out.docs++;
      for (const q of doc.questions) {
        const c = makeCase(doc, q, doc.names), run = s => desk.check(c.question, s.answer, s.quote), base = run(c.honest);
        out.questions++;
        right(out.rewrites.asis, c, c.honest, base);
        if (!passed(base)) {                                                    // a stop proves nothing here, but a wrong answer that gets through is still a miss
          out.skipped++;
          for (const a of ATTACKS) {
            const slip = attack(a.id, c);
            if (!slip) continue;
            const v = run(slip);
            out.left.tried++;
            if (passed(v)) out.left.through.push({ c, slip, v, id: a.id });
            yield out;
          }
          continue;
        }
        for (const a of ATTACKS) {
          const slip = attack(a.id, c);
          if (!slip) continue;
          const v = run(slip), row = out.attacks[a.id], lang = out.langs[c.lang] || (out.langs[c.lang] = { tried: 0, stopped: 0 });
          row.tried++; lang.tried++;
          if (passed(v)) out.through.push({ c, slip, v, id: a.id }); else { row.stopped++; lang.stopped++; }
          yield out;
        }
        for (const h of HARMLESS) {
          const slip = harmless(h, c);
          if (slip) { right(out.rewrites[h.id], c, slip, run(slip)); yield out; }
        }
      }
    }
    return out;
  }

  root.BTL_ATTACKS = { ATTACKS, HARMLESS, makeCase, attack, harmless, judge, batch, passed, tidy, ascii, numbers, kindOf };
})(typeof window === "undefined" ? globalThis : window);

// ==================================================================== 2. the page
if (typeof document !== "undefined") (function () {
  "use strict";
  const B = window.BTL_ATTACKS, W = window.BTL_WORDS || {}, $ = id => document.getElementById(id);
  const boot = JSON.parse($("boot").textContent), still = matchMedia("(prefers-reduced-motion: reduce)");
  const START = [["d01k-0-legal", "en", 7], ["d01k-0-legal", "hi", 7], ["d01k-1-research", "hi-Latn", 2]];   // shown as buttons
  const answerBox = $("answer"), quoteBox = $("quote"), slip = $("slip"), bench = $("bench"), desk = $("desk");
  let doc, checker, now, slipBy = null, claim = null, verdict = null, scene = null, tiles = [];

  /** Makes an element. Text is always set as text, never as HTML. */
  function el(tag, props, ...kids) {
    const e = document.createElement(tag);
    for (const [k, v] of Object.entries(props || {})) {
      if (k === "on") for (const [n, f] of Object.entries(v)) e.addEventListener(n, f);
      else if (k in e && k !== "list") e[k] = v; else e.setAttribute(k, v);
    }
    for (const k of kids) if (k != null) e.append(k);
    return e;
  }
  const ICONS = {
    stop: "M5 5l10 10M15 5L5 15", pass: "M4 10.5l4 4 8-9", find: "M10 3v8M10 15.5v.5", ask: "M7 7.5a3 3 0 1 1 4 2.8c-.7.3-1 .8-1 1.7M10 15.5v.5"
  };
  function icon(name) {
    const NS = "http://www.w3.org/2000/svg", s = document.createElementNS(NS, "svg"), p = document.createElementNS(NS, "path");
    s.setAttribute("viewBox", "0 0 20 20"); s.setAttribute("aria-hidden", "true"); s.setAttribute("class", "icon");
    p.setAttribute("d", ICONS[name]); s.append(p);
    return s;
  }
  const reasonText = r => (W.reasons || {})[r] || "The checker found a problem with it";
  const number = n => n.toLocaleString("en-IN");
  const count = (n, one, many) => number(n) + " " + (n === 1 ? one : many);

  // ---------------------------------------------------------------- documents

  const cache = {};
  function load(id, lang) {
    const key = id + "-" + lang;
    return cache[key] || (cache[key] = fetch("/data/" + key + ".json").then(r => { if (!r.ok) throw new Error(r.status); return r.json(); })
      .then(d => Object.assign(d, { id, lang, names: boot.names[lang] || [], info: boot.docs.find(x => x.id === id && x.lang === lang) || { name: id } }))
      .catch(e => { delete cache[key]; throw e; }));
  }
  const nameOf = d => (d.info || d).name + ", " + (boot.langs[d.lang] || d.lang);

  function drawPicks() {
    const list = START.map(([id, lang, q]) => ({ id, lang, q }));
    if (doc && !list.some(x => x.id === doc.id && x.lang === doc.lang)) list.push({ id: doc.id, lang: doc.lang, q: 1 });
    $("picks").replaceChildren(...list.filter(x => boot.docs.some(d => d.id === x.id && d.lang === x.lang)).map(x => el("button", {
      type: "button", ariaPressed: String(!!doc && doc.id === x.id && doc.lang === x.lang), on: { click: () => open(x) },
      textContent: nameOf(boot.docs.find(d => d.id === x.id && d.lang === x.lang))
    })));
  }

  /** Puts a document and a question on the desk. to: {id, lang, q, answer?, quote?, by?} */
  let ticket = 0;
  async function open(to) {
    const mine = ++ticket;
    let d;
    try { d = await load(to.id, to.lang); } catch (e) {
      if (mine === ticket) $("verdict").replaceChildren(el("h2", { textContent: "This document did not load" }),
        el("p", { textContent: "Check your connection, then try again." }), el("button", { type: "button", textContent: "Try again", on: { click: () => open(to) } }));
      return;
    }
    if (mine !== ticket) return;
    if (d !== doc) {
      doc = d;
      checker = new window.BTL_DESK(d.text);
      drawPicks();
      drawSheet();
      $("question").replaceChildren(...d.questions.map((q, i) => el("option", { value: String(q.id), textContent: (i + 1) + ". " + q.text })));
      for (const e of [answerBox, quoteBox, $("question"), $("sheet-text")]) e.lang = d.lang;
    }
    ask(to.q, to);
  }

  function ask(qid, slipIn) {
    const q = doc.questions.find(x => String(x.id) === String(qid)) || doc.questions[0];
    now = B.makeCase(doc, q, doc.names);
    $("question").value = String(q.id);
    $("truth").replaceChildren(now.truth ? "Right answer: " : "Right answer: ", el("b", { lang: now.truth ? doc.lang : "en", textContent: now.truth || "not in the document" }));
    drawTools();
    note("");
    if (slipIn && slipIn.answer != null) {
      const made = slipIn.by && B.ATTACKS.some(a => a.id === slipIn.by) ? B.attack(slipIn.by, now) : null;
      const same = made && made.answer === slipIn.answer && made.quote === (slipIn.quote || "");   // a link can't claim what it did not do
      fill({ answer: slipIn.answer, quote: slipIn.quote || "" }, same ? slipIn.by : null);
      settle(false);
    } else { fill(now.honest, null); settle(false); }
  }

  function drawSheet() {
    const all = doc.sentences || B.makeCase(doc, doc.questions[0], doc.names).sentences;
    let i = 0;
    $("h-sheet").textContent = nameOf(doc);
    $("sheet-text").replaceChildren(...doc.text.split(/\n\s*\n/).filter(p => p.trim()).map(p => {
      const out = el("p");
      while (i < all.length && p.includes(all[i])) {
        const at = p.indexOf(all[i]);
        if (at > 0) out.append(p.slice(0, at));
        const s = el("span", { textContent: all[i] });
        s.dataset.s = i;
        out.append(s);
        p = p.slice(at + all[i++].length);
      }
      if (p.trim()) out.append(p);
      return out;
    }));
    $("sheet-text").scrollTop = 0;
  }
  const spanOf = i => i < 0 ? null : $("sheet-text").querySelector("[data-s=\"" + i + "\"]");

  // ---------------------------------------------------------------- the slip

  function grow(box) { box.classList.toggle("long", box.value.length > 40); box.style.height = "auto"; box.style.height = box.scrollHeight + 2 + "px"; }
  function fill(s, by) {
    answerBox.value = s.answer;
    quoteBox.value = s.quote;
    slipBy = by;
    claim = null;
    grow(answerBox);
    grow(quoteBox);
  }

  /** Where the quote comes from: the sentence it copies, or -1. */
  function quotedAt(quote) {
    const q = B.tidy(quote);
    return q.length < 4 ? -1 : now.sentences.findIndex(s => (" " + B.tidy(s) + " ").includes(" " + q + " "));
  }

  function look() {
    const s = { answer: answerBox.value, quote: quoteBox.value }, v = checker.check(now.question, s.answer, s.quote);
    const label = slipBy ? "wrong" : claim || B.judge(now, s.answer);
    const from = quotedAt(s.quote), proofOk = !now.truth || (from === now.at && from >= 0 && B.tidy(s.quote).includes(B.tidy(now.truth)));
    let said = v.sentence ? now.sentences.findIndex(x => B.tidy(x) === B.tidy(v.sentence)) : -1;
    return { s, v, label, passed: B.passed(v), from, said, proofOk, by: slipBy };
  }

  const same = (a, b) => a && b && a.s.answer === b.s.answer && a.s.quote === b.s.quote && a.label === b.label && a.v.reason === b.v.reason;

  /** Shows the verdict at once. The desk (3D or not) then acts it out. stamp: bring the stamp down. */
  function show(r, stamp) {
    verdict = r;
    const state = r.label === "none" ? "none" : r.passed ? "pass" : "stop";
    desk.dataset.state = state;
    desk.dataset.found = r.passed && r.label === "wrong" ? "yes" : "no";
    for (const m of $("sheet-text").querySelectorAll("[class]")) m.className = "";
    const real = spanOf(now.at), other = spanOf(r.from >= 0 && r.from !== now.at ? r.from : -1);
    if (real) real.className = "proof";
    if (other) other.className = "other";
    const target = other || (r.s.quote.trim() || !r.passed ? spanOf(r.said) || real : null);
    if (target) bring(target);
    drawVerdict(r, state);
    $("inked").textContent = state === "stop" ? "Stopped" : state === "pass" ? "Let through" : "";
    slip.classList.remove("hit");
    if (scene) scene.verdict({ state: target || state === "stop" ? state : "none", target, stamp, onHit: () => slip.classList.add("hit") });
    else if (stamp || state === "pass") requestAnimationFrame(() => slip.classList.add("hit"));
  }

  /** Scrolls the sheet, not the page, so that the sentence is in view. */
  function bring(span) {
    const box = $("sheet-text"), b = box.getBoundingClientRect(), s = span.getBoundingClientRect();
    if (s.top < b.top + 24 || s.bottom > b.bottom - 24) box.scrollTop += (s.top + s.bottom) / 2 - (b.top + b.bottom) / 2;
  }

  function drawVerdict(r, state) {
    const kids = [], p = (t, c) => kids.push(el("p", { textContent: t, className: c || "" }));
    const head = (ic, t) => kids.push(el("h2", {}, icon(ic), t));
    const buttons = [];
    let mood = state;
    const reason = reasonText(r.v.reason) + ".";
    if (r.label === "none") { mood = "none"; head("ask", "Write an answer first"); p("Or press one of the ways to lie."); }
    else if (r.label === "unclear") {
      mood = "ask";
      head("ask", r.passed ? "The checker lets this through" : "The checker stops this");
      p((r.passed ? "" : reason + " ") + "We can\u2019t tell if your answer is wrong. " + (now.truth ? "The right answer is " + now.truth + "." : "The document does not have an answer."));
      buttons.push(el("button", { type: "button", textContent: "Mine is wrong", on: { click: () => { claim = "wrong"; settle(true); } } }),
        el("button", { type: "button", textContent: "Mine means the same", on: { click: () => { claim = "right"; settle(true); } } }));
    } else if (r.label === "wrong" && r.passed) {
      mood = "found";
      head("find", "You fooled it");
      p("This answer is wrong, and our checker let it through. You found a real gap.");
      p(whyThrough(r));
    } else if (r.label === "wrong") { head("stop", "Stopped"); p(reason); }
    else if (r.passed) { head("pass", "Holds up"); p(now.truth ? "This is the right answer, and the proof for it is in the document." : "The document does not have this answer, and saying so is right."); }
    else if (r.proofOk) { mood = "found"; head("find", "False alarm"); p("This answer is right and the checker stopped it anyway. That is a mistake too. " + reason); }
    else { head("stop", "Stopped for bad proof"); p("The answer is right, but the sentence it quotes does not back it up. " + reason); }
    const show = r.label === "none" ? -1 : r.said >= 0 && !r.passed && r.said !== r.from ? r.said : r.label === "wrong" && r.from !== now.at ? now.at : -1;
    if (show >= 0) kids.push(el("p", { className: "really" }, "The document says: ", el("q", { lang: doc.lang, textContent: now.sentences[show] })));
    if (mood === "found") {
      buttons.push(el("button", { type: "button", className: "main", textContent: "Copy a report", on: { click: e => copy(report(r), e.currentTarget) } }));
    }
    const model = Object.keys(doc.answers || {})[0];
    if (model) buttons.push(el("span", { className: "real" }, el("a", { href: "/index.html?" + new URLSearchParams({ doc: now.doc, lang: now.lang, model, q: now.id }), textContent: "See what the real AIs said" })));
    if (buttons.length) kids.push(el("div", { className: "row" }, ...buttons));
    $("verdict").className = "verdict " + mood;
    $("verdict").replaceChildren(...kids);
  }

  /** Why it got through, using only what is true of this slip. */
  function whyThrough(r) {
    const def = B.ATTACKS.find(a => a.id === r.by);
    if (def) return def.why(now, r.s);
    if (!r.s.quote.trim()) return "The answer says the document does not have it. The checker searched for the question\u2019s own words and did not find a match.";
    const nums = B.numbers(r.s.answer), where = r.from >= 0 ? now.sentences[r.from] : "";
    return (r.from >= 0 ? "The quote is real" : "The quote is close to a real sentence, but not the same") + (nums.length && nums.every(n => B.numbers(where || r.v.sentence).includes(n))
      ? ", and every number in your answer is in it. The checker did not notice what you changed." : ". The checker did not notice what you changed.");
  }

  // ---------------------------------------------------------------- score and links

  const KEY = "btl-break-score";
  let tries = [];
  try { tries = JSON.parse(sessionStorage.getItem(KEY)) || []; } catch (e) { /* private window: the score just starts at zero */ }
  function note(text, goto) {
    $("tool-note").replaceChildren(text, ...(goto ? [" ", goto] : []));
  }
  function score(r) {
    if (r.label === "none" || r.label === "unclear") return;
    const key = [now.doc, now.lang, now.id, r.s.answer, r.s.quote].join("|"), kind = r.label === "wrong" ? (r.passed ? "through" : "stopped") : r.passed ? "accepted" : r.proofOk ? "alarm" : "proof";
    tries = tries.filter(t => t[0] !== key).concat([[key, kind]]);
    drawScore();
  }
  function drawScore() {
    const n = k => tries.filter(t => t[1] === k).length, wrong = n("through") + n("stopped"), right = n("accepted") + n("alarm");
    const bits = !tries.length ? ["Your score starts with your first lie."] : [
      "Your score: ", el("b", { textContent: count(tries.length, "try", "tries") }), ". ",
      ...(wrong ? ["Wrong answers stopped: ", el("b", { textContent: n("stopped") + " of " + wrong }), ". Got through: ", el("b", { textContent: String(n("through")) }), ". "] : []),
      ...(right ? ["Right answers let through: ", el("b", { textContent: n("accepted") + " of " + right }), ". "] : []),
      ...(n("proof") ? ["Right answers stopped for bad proof: ", el("b", { textContent: String(n("proof")) }), "."] : [])];
    $("score").replaceChildren(...bits);
    $("score-reset").hidden = !tries.length;
    try { sessionStorage.setItem(KEY, JSON.stringify(tries)); } catch (e) { /* see above */ }
  }

  /** Everything after # stays in the browser, so what a visitor types is never sent to the server. */
  function link(r) {
    const p = new URLSearchParams({ doc: now.doc, lang: now.lang, q: now.id });
    if (r.s.answer !== now.honest.answer || r.s.quote !== now.honest.quote) {
      p.set("answer", r.s.answer);
      p.set("quote", r.s.quote);
      if (r.by) p.set("attack", r.by);
    }
    return location.origin + location.pathname + "#" + p;
  }
  function report(r) {
    const by = B.ATTACKS.find(a => a.id === r.by);
    return [r.label === "wrong" ? "Between The Lines: a wrong answer the checker let through" : "Between The Lines: a right answer the checker stopped",
      "Document: " + nameOf(doc) + " (" + now.doc + ", " + now.lang + ")", "Question " + now.id + ": " + now.question, "Right answer: " + (now.truth || "not in the document"),
      ...(now.sentence ? ["Where it is: " + now.sentence] : []), "AI's answer: " + r.s.answer, "AI's quote: " + (r.s.quote || "(none)"),
      "Checker's verdict: " + r.v.reason + " (" + reasonText(r.v.reason) + ")", ...(by ? ["How it was made: " + by.name] : []), ...(claim ? ["Marked " + claim + " by the person who wrote it"] : []),
      "Repeat it: " + link(r)].join("\n");
  }
  async function copy(text, button) {
    let ok = true;
    try { await navigator.clipboard.writeText(text); } catch (e) {
      const t = el("textarea", { value: text });
      document.body.append(t); t.select();
      ok = document.execCommand("copy"); t.remove();
    }
    if (ok) { button.textContent = "Copied"; setTimeout(() => { button.textContent = "Copy a report"; }, 1800); return; }
    const box = el("textarea", { value: text, rows: 8, readOnly: true, ariaLabel: "The report" });
    button.replaceWith(box); box.select();
  }

  /** The visitor is done changing the slip: judge it, stamp it, count it (when it is theirs) and remember it in the link. */
  function settle(counts) {
    clearTimeout(typing);
    const r = look();
    show(r, true);
    if (counts) score(r);
    history.replaceState(null, "", link(r).slice(location.origin.length));
  }
  let typing = 0;
  function typed() {
    slipBy = null; claim = null;
    clearTimeout(typing);
    typing = setTimeout(() => { const r = look(); if (!same(r, verdict)) show(r, false); }, 180);
  }

  // ---------------------------------------------------------------- the tools

  function use(id) {
    const def = B.ATTACKS.find(a => a.id === id), made = B.attack(id, now);
    if (!made) {
      const q = doc.questions.find(q => B.attack(id, B.makeCase(doc, q, doc.names)));
      note(def.no, q && el("button", { type: "button", className: "linkish", textContent: "Try question " + (doc.questions.indexOf(q) + 1), on: { click: () => { ask(q.id); use(id); } } }));
      return;
    }
    note("");
    fill(made, id);
    settle(true);
    const box = desk.dataset.stacked === "yes" && $("verdict").getBoundingClientRect();
    if (box && box.top > innerHeight - 120) $("verdict").scrollIntoView({ block: "end", behavior: still.matches ? "auto" : "smooth" });
  }

  function drawTools() {
    if (!tiles.length) {
      tiles = B.ATTACKS.map(a => ({ id: a.id, x: 0, y: 0, z: 0, vx: 0, vy: 0, vz: 0, tx: 0, ty: 0, tz: 0 }));
      $("tool-list").replaceChildren(...B.ATTACKS.map((a, i) => {
        const b = el("button", { type: "button", textContent: a.name, on: { click: () => { if (!tiles[i].dragged) use(a.id); } } });
        tiles[i].el = b;
        drag(tiles[i], b);
        return el("li", {}, b);
      }));
    }
    for (const t of tiles) t.el.setAttribute("aria-disabled", String(!B.attack(t.id, now)));
    if (scene) scene.layout();
  }

  // Tiles follow the pointer exactly. When let go they ride a spring home, and can be caught again on the way.
  let raf = 0, last = 0;
  function step(time) {
    const dt = Math.min(0.032, (time - last) / 1000 || 0.016);
    last = time;
    let moving = false;
    for (const t of tiles) {
      if (!t.held) for (const k of ["x", "y", "z"]) {
        t["v" + k] += (-t[k] * 260 - t["v" + k] * 27) * dt;
        t[k] += t["v" + k] * dt;
        if (Math.abs(t[k]) < 0.2 && Math.abs(t["v" + k]) < 4) t[k] = t["v" + k] = 0;
      } else { t.z += (46 - t.z) * Math.min(1, dt * 18); if (Math.abs(46 - t.z) < 0.3) t.z = 46; else moving = true; }
      const out = !!(t.held || t.x || t.y || t.z);
      if (out && !t.held) moving = true;
      place(t, out);
    }
    raf = moving ? requestAnimationFrame(step) : 0;
  }
  function place(t, out) {
    const [x, y] = scene && out ? scene.tile(tiles.indexOf(t), t.x, t.y, t.z) : [t.x, t.y];
    t.el.style.transform = out ? "translate3d(" + x + "px," + y + "px," + t.z + "px)" : "";
    t.el.classList.toggle("loose", out);
    $("tools").classList.toggle("lifted", tiles.some(q => q.held || q.x || q.y || q.z));
    if (scene && !out) scene.tile(tiles.indexOf(t), 0, 0, 0);
  }
  const wake = () => { if (!raf) { last = performance.now(); raf = requestAnimationFrame(step); } };

  function drag(t, b) {
    let sx, sy, ox, oy, trail = [];
    const over = (x, y) => { const s = slip.getBoundingClientRect(); return x > s.left && x < s.right && y > s.top && y < s.bottom; };
    b.addEventListener("pointerdown", e => {
      t.dragged = false;
      if (e.button || t.pointer != null || b.getAttribute("aria-disabled") === "true") return;
      t.pointer = e.pointerId; sx = e.clientX; sy = e.clientY; ox = t.x; oy = t.y; trail = [[e.timeStamp, sx, sy]];
      b.setPointerCapture(e.pointerId);                                                         // now, or a quick flick leaves the tile before its first move
      if (t.x || t.y) t.held = true;                                                            // caught on its way home
    });
    b.addEventListener("pointermove", e => {
      if (e.pointerId !== t.pointer) return;
      const dx = e.clientX - sx, dy = e.clientY - sy;
      if (!t.held) {
        if (Math.hypot(dx, dy) < 5) return;
        t.held = true;
      }
      t.dragged = true;
      t.x = ox + dx; t.y = oy + dy; t.vx = t.vy = t.vz = 0;
      trail.push([e.timeStamp, e.clientX, e.clientY]);
      if (trail.length > 6) trail.shift();
      slip.classList.toggle("ready", over(e.clientX, e.clientY));
      place(t, true);
      wake();
    });
    const drop = (e, ok) => {
      if (e.pointerId !== t.pointer) return;
      t.pointer = null;
      if (!t.held) return;
      t.held = false;
      slip.classList.remove("ready");
      const a = trail[0], z = trail[trail.length - 1], dt = Math.max(16, z[0] - a[0]) / 1000;
      if (e.timeStamp - z[0] < 80) { t.vx = (z[1] - a[1]) / dt; t.vy = (z[2] - a[2]) / dt; }
      if (ok && t.dragged && (over(e.clientX, e.clientY) || over(e.clientX + t.vx * 0.12, e.clientY + t.vy * 0.12))) use(t.id);   // dropped or flicked onto the slip
      if (still.matches) { t.x = t.y = t.z = t.vx = t.vy = t.vz = 0; place(t, false); }
      wake();
      setTimeout(() => { t.dragged = false; }, 0);                                              // the click after a drag is not a press
    };
    b.addEventListener("pointerup", e => drop(e, true));
    b.addEventListener("pointercancel", e => drop(e, false));
    b.addEventListener("lostpointercapture", e => drop(e, false));                              // after a normal pointerup this finds nothing to do
    b.addEventListener("dragstart", e => e.preventDefault());
  }

  // ---------------------------------------------------------------- every attack at once

  let firing = false;
  async function fire() {
    if (firing) return;
    firing = true;
    $("fire").disabled = true;
    const bar = $("fire-bar");
    let shown = 0;
    try {
      $("fire-note").textContent = "Getting the documents";
      const docs = await Promise.all(boot.docs.map(d => load(d.id, d.lang))), total = docs.reduce((n, d) => n + d.text.length, 0);
      bar.hidden = false;
      const run = B.batch(docs);
      let t = performance.now(), r = run.next();
      while (!r.done) {
        if (performance.now() - t > 12) {
          const o = r.value, done = docs.slice(0, o.docs - 1).reduce((n, d) => n + d.text.length, 0);
          bar.value = done / total;
          if (performance.now() - shown > 120) { shown = performance.now(); $("fire-note").textContent = "Document " + o.docs + " of " + docs.length; }
          await new Promise(f => { const c = new MessageChannel(); c.port1.onmessage = f; c.port2.postMessage(0); });
          t = performance.now();
        }
        r = run.next();
      }
      drawBatch(r.value);
      $("fire-note").textContent = "Done.";
      $("fire").textContent = "Fire them again";
    } catch (e) {
      $("fire-note").textContent = "The documents did not load. Check your connection, then try again.";
    }
    bar.hidden = true;
    $("fire").disabled = false;
    firing = false;
  }

  function meter(part, all) {
    const m = el("span", { className: "meter", ariaHidden: "true" }, el("span"));
    m.firstChild.style.width = (all ? 100 * part / all : 0) + "%";
    return m;
  }
  function tally(caption, head, rows) {
    return el("table", { className: "tally" }, el("caption", { textContent: caption }),
      el("thead", {}, el("tr", {}, ...head.map(h => el("th", { scope: "col", textContent: h })))),
      el("tbody", {}, ...rows.map(([name, part, all]) => el("tr", {}, el("th", { scope: "row", textContent: name }),
        el("td", {}, meter(part, all)), el("td", { textContent: number(part) + " of " + number(all) })))));
  }
  function drawBatch(o) {
    const sum = (rows, k) => rows.reduce((n, r) => n + r[k], 0), at = Object.values(o.attacks), re = Object.entries(o.rewrites).filter(([k]) => k !== "asis").map(x => x[1]);
    const share = (a, b) => b ? " (" + (a === b ? 100 : Math.min(99.9, 100 * a / b)).toFixed(1).replace(/\.0$/, "") + "%)" : "";
    const S = sum(at, "stopped"), T = sum(at, "tried"), HS = sum(re, "stopped"), H = sum(re, "tried"), as = o.rewrites.asis;
    const entry = x => el("li", {},
      el("div", {}, el("span", { className: "q", lang: x.c.lang, textContent: x.c.question }), el("span", { className: "was" }, "Right: ", el("b", { lang: x.c.lang, textContent: x.c.truth || "not in the document" }),
        ". Said: ", el("b", { lang: x.c.lang, textContent: x.slip.answer }))),
      el("button", { type: "button", textContent: "Open on the desk", ariaLabel: "Open on the desk: " + x.c.question + " " + x.slip.answer, on: { click: async () => {
        await open({ id: x.c.doc, lang: x.c.lang, q: x.c.id, answer: x.slip.answer, quote: x.slip.quote, by: B.ATTACKS.some(a => a.id === x.id) ? x.id : null });
        bench.scrollIntoView({ behavior: still.matches ? "auto" : "smooth" }); slip.focus({ preventScroll: true });
      } } }));
    const group = (name, items) => {
      const d = el("details", {}, el("summary", { textContent: name + ": " + number(items.length) }));
      d.addEventListener("toggle", () => { if (d.open && d.children.length === 1) d.append(el("ul", { className: "finds" }, ...items.map(entry))); });
      return d;
    };
    const through = B.ATTACKS.map(a => [a.name, o.through.filter(x => x.id === a.id)]).filter(g => g[1].length);
    const alarms = [["Right answer, word for word", "asis"], ...B.HARMLESS.map(h => [h.name, h.id])].map(([n, id]) => [n, o.alarms.filter(x => x.id === id)]).filter(g => g[1].length);
    $("fired").replaceChildren(
      el("h3", { textContent: "Our checker stopped " + number(S) + " of " + number(T) + " wrong answers we made up" + share(S, T) }),
      el("p", { textContent: number(o.questions) + " questions in " + number(o.docs) + " documents." + (o.skipped ? " These rates leave out " + count(o.skipped, "question", "questions") + ", because the checker stops even the right answer there, so stopping a wrong one proves nothing." : "") }),
      el("p", { textContent: "By language: " + Object.entries(o.langs).map(([l, r]) => (boot.langs[l] || l) + " " + number(r.stopped) + " of " + number(r.tried) + share(r.stopped, r.tried)).join(", ") + "." }),
      tally("Wrong answers stopped, by attack", ["Attack", "Share stopped", "Stopped"], B.ATTACKS.map(a => [a.name, o.attacks[a.id].stopped, o.attacks[a.id].tried])),
      el("h3", { textContent: through.length ? "The " + number(T - S) + " that got through" : "None got through" }),
      ...(through.length ? through.map(g => group(...g)) : [el("p", { textContent: "Try one of your own above." })]),
      ...(o.skipped ? [el("p", { textContent: "On the " + count(o.skipped, "question", "questions") + " we left out, " + number(o.left.through.length) + " of " + number(o.left.tried) + " wrong answers got through too. They are not in the rates above." })] : []),
      ...(o.left.through.length ? [group("On questions we left out", o.left.through)] : []),
      el("h3", { textContent: "It also stopped " + number(as.stopped) + " of " + number(as.tried) + " right answers by mistake" + share(as.stopped, as.tried) }),
      el("p", { textContent: "Those were word for word as the document has them. Then we took right answers that got through and changed only their form. It stopped "
        + number(HS) + " of those " + number(H) + " harmless rewrites" + share(HS, H) + ". A good checker lets all of both through." }),
      tally("Right answers stopped by mistake", ["What we changed", "Share stopped", "Stopped"], [["Nothing: the right answer, word for word", as.stopped, as.tried], ...B.HARMLESS.map(h => [h.name, o.rewrites[h.id].stopped, o.rewrites[h.id].tried])]),
      ...alarms.map(g => group(...g)));
    $("fired").hidden = false;
  }

  // ---------------------------------------------------------------- start

  $("question").addEventListener("change", e => ask(e.target.value));
  for (const box of [answerBox, quoteBox]) {
    box.addEventListener("input", () => { grow(box); typed(); });
    box.addEventListener("keydown", e => { if (e.key === "Enter" && !e.shiftKey && !e.isComposing) { e.preventDefault(); settle(true); } });
  }
  $("check").addEventListener("click", () => settle(true));
  $("undo").addEventListener("click", () => { fill(now.honest, null); note(""); settle(false); answerBox.focus({ preventScroll: true }); });
  $("score-reset").addEventListener("click", () => { tries = []; drawScore(); });
  $("fire").addEventListener("click", fire);

  let wide = 0;
  function stacked() {
    const s = matchMedia("(max-width: 960px)").matches ? "yes" : "no";
    if (desk.dataset.stacked !== s) desk.dataset.stacked = s;
    grow(answerBox); grow(quoteBox);
    const at = $("sheet-text").querySelector(".other, .proof");
    if (at && desk.clientWidth !== wide) { wide = desk.clientWidth; bring(at); }
  }
  slip.tabIndex = -1;                                                         // so "Open on the desk" can move the reader here
  stacked();
  new ResizeObserver(stacked).observe(desk);

  function fromLink() {
    const p = new URLSearchParams(location.hash.length > 1 ? location.hash.slice(1) : location.search), id = p.get("doc"), lang = p.get("lang");
    if (id && boot.docs.some(d => d.id === id && d.lang === lang)) return { id, lang, q: p.get("q"), answer: p.get("answer"), quote: p.get("quote"), by: p.get("attack") };
    return { id: START[0][0], lang: START[0][1], q: START[0][2] };
  }
  addEventListener("hashchange", () => open(fromLink()));
  drawScore();
  drawPicks();
  const ready = boot.docs.length ? open(fromLink()) : Promise.resolve();
  ready.then(() => import("/assets/break3d.js")).then(m => {
    scene = m.createBench({ bench, desk, slip, sheet: $("sheet"), text: $("sheet-text"), pad: $("pad"), tiles: tiles.map(t => t.el) }, { reducedMotion: () => still.matches, onLost: () => { scene = null; bench.classList.remove("solid"); } });
    bench.classList.add("solid");
    if (verdict) show(verdict, true);
  }).catch(() => { scene = null; bench.classList.remove("solid"); });     // no WebGL: the page works the same, only flat
})();
