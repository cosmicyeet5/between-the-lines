// The checker (fact-check desk) in the browser. Same rules as btl.desk.FactCheckDesk and Details; word lists come from
// words.js, which export-site writes from the Java constants. Nothing typed here leaves the page.
(function (root) {
  "use strict";
  var W = root.BTL_WORDS || { small: [], who: [], notFound: [] };
  var MIN_MATCH = 0.55, CLEARLY_BETTER = 0.20, QUOTE_THRESHOLD = 0.85, MIN_FUZZY = 10, MAX_CANDIDATES = 25;

  function basic(s) {
    return String(s == null ? "" : s).normalize("NFC")
      .replace(/[\u200B\u200C\u200D\u2060\uFEFF\u00AD]/g, "")
      .replace(/[\u0966-\u096F]/g, function (c) { return String.fromCharCode(c.charCodeAt(0) - 0x0966 + 48); })
      .replace(/[\u0AE6-\u0AEF]/g, function (c) { return String.fromCharCode(c.charCodeAt(0) - 0x0AE6 + 48); })
      .toLowerCase().replace(/[\u00A0\u2007\u202F\t\r\n]/g, " ").replace(/ {2,}/g, " ").trim();
  }
  function plain(s) {
    return basic(s).replace(/(\d)[,\u066C](?=\d)/g, "$1").replace(/[^\p{L}\p{M}\p{N}]+/gu, " ").trim();
  }
  function wordSet(s) { return new Set(plain(s).split(" ").filter(Boolean)); }
  /** Spaces are listed one by one because \s means more in JavaScript than in Java. */
  function sentences(text) {
    var out = [];
    String(text).split(/\n[ \t\n\v\f\r]*\n/).forEach(function (p) {
      p.replace(/([.?!\u0964])[ \t\n\v\f\r]+/g, "$1\u0001").split("\u0001").forEach(function (s) { if (s.trim()) out.push(s.trim()); });
    });
    return out;
  }
  function sameStem(a, b) {
    var shorter = Math.min(a.length, b.length), same = 0;
    while (same < shorter && a[same] === b[same]) same++;
    return same >= 3 && same >= shorter - 1 && Math.max(a.length, b.length) - same <= 3 && !/^\d/.test(a);
  }
  function hasWord(set, w) {
    if (set.has(w)) return true;
    for (var x of set) if (sameStem(x, w)) return true;
    return false;
  }
  function levenshtein(a, b) {
    var prev = [], cur = [], i, j;
    for (j = 0; j <= b.length; j++) prev[j] = j;
    for (i = 1; i <= a.length; i++) {
      cur = [i];
      for (j = 1; j <= b.length; j++) {
        cur[j] = Math.min(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + (a[i - 1] === b[j - 1] ? 0 : 1));
      }
      prev = cur;
    }
    return prev[b.length];
  }
  function similarity(a, b) {
    var max = Math.max(a.length, b.length);
    return max ? 1 - levenshtein(a, b) / max : 1;
  }

  // ---------------------------------------------------------------- details: numbers with units, names, "not"
  // The same steps in the same order as btl.desk.Details. Look there for the reasons behind each rule.
  var GROUPED = /^[0-9]{1,3}(?:[,\u066C][0-9]{2,3})*[,\u066C][0-9]{3}(?![0-9])/;
  var ORDINAL = new Set(["st", "nd", "rd", "th"]), DASH = new Set(["-", "\u2212", "\u2013"]);
  var D = {}, given = W.details || {};
  ["measures", "multipliers", "numbers", "months", "rates"].forEach(function (k) {
    D[k] = new Map(Object.entries(given[k] || {}));
  });
  ["each", "eachAfter", "half", "between", "range", "square", "point", "percentage", "minus", "less", "not", "is",
    "titles", "endings", "asksName", "yesNo"].forEach(function (k) { D[k] = new Set(given[k] || []); });
  var SMALL = new Set(W.small), WHO = new Set(W.who);

  function digit(c) { return c >= "0" && c <= "9" && c.length === 1; }
  function wordChar(c) { return !digit(c) && /^[\p{L}\p{M}\p{N}]$/u.test(c); }
  function charAt(s, i) { return String.fromCodePoint(s.codePointAt(i)); }
  function wordEnd(s, i) {
    while (i < s.length && wordChar(charAt(s, i))) i += charAt(s, i).length;
    return i;
  }

  function Read(text) {
    this.tokens = []; this.nums = []; this.rates = []; this.less = false; this.not = false;
    this.scan(basic(text));
    this.markCodes();
    for (var i = 0; i < this.tokens.length;) {
      var next = this.numericDate(i);
      if (next === i) next = this.number(i);
      i = next === i ? i + 1 : next;
    }
    this.findMeasures();
    this.ranges();
    this.findMonths();
    for (i = 0; i < this.tokens.length; i++) {
      var rate = this.rateAt(i, false);
      if (rate) this.rates.push({ at: i, unit: rate });
      if (this.is(D.less, i)) this.less = true;
      if (this.is(D.not, i) || this.text(i) === "t" && this.text(i - 2).endsWith("n")) this.not = true;
    }
    var self = this;
    this.nums.forEach(function (n) { n.denied = self.denied(n); });
  }
  Read.prototype = {
    text: function (i) { return this.tokens[i] ? this.tokens[i].text : ""; },
    glued: function (i) { return i > 0 && i < this.tokens.length && this.tokens[i - 1].end === this.tokens[i].start; },
    isDigits: function (i) { return !!this.tokens[i] && this.tokens[i].type === "n"; },
    is: function (words, i) { var t = this.tokens[i]; return !!t && t.type !== "x" && words.has(t.text); },
    required: function () {
      var out = this.nums.filter(function (n) { return n.text !== null || n.measure && !n.measure.startsWith("COUNT:") || n.scaled; });
      var sure = out.filter(function (n) { return n.text !== null || n.value !== 1; });
      return sure.length ? sure : out;
    },
    ratesOf: function (n) {
      if (n.rate) return [n.rate];
      return this.rates.filter(function (r) { return r.at < n.from; }).map(function (r) { return r.unit; });
    },
    scan: function (s) {
      var i = 0;
      while (i < s.length) {
        var c = charAt(s, i), start = i;
        if (c === " ") { i++; continue; }
        if (digit(c)) {
          var m = GROUPED.exec(s.slice(i));
          if (m) i += m[0].length; else while (digit(s.charAt(i))) i++;
          while (s.charAt(i) === "." && digit(s.charAt(i + 1))) { i++; while (digit(s.charAt(i))) i++; }
          this.tokens.push({ type: "n", text: s.slice(start, i).replace(/[,\u066C]/g, ""), start: start, end: i });
        } else if (wordChar(c)) {
          i = wordEnd(s, i);
          this.tokens.push({ type: "w", text: s.slice(start, i), start: start, end: i });
        } else {
          i += c.length;
          this.tokens.push({ type: "s", text: c, start: start, end: i });
        }
      }
    },
    markCodes: function () {
      for (var i = 0; i < this.tokens.length; i++) {
        if (!this.isDigits(i)) continue;
        if (this.glued(i + 1) && this.tokens[i + 1].type === "w") {
          var w = this.text(i + 1);
          if (ORDINAL.has(w)) this.tokens.splice(i + 1, 1);
          else if (!D.measures.has(w) && !D.multipliers.has(w) && !D.months.has(w)) this.tokens[i].type = "x";
        }
        if (this.glued(i) && this.tokens[i - 1].type === "w" && !D.measures.has(this.text(i - 1))
            && !D.months.has(this.text(i - 1))) this.tokens[i].type = "x";
      }
    },
    add: function (text, raw, month, from, to) {
      var n = { text: text, raw: raw, value: raw, scaled: false, measure: null, rate: null, month: month, minus: false,
        denied: false, from: from, to: to };
      this.nums.push(n);
      return n;
    },
    numericDate: function (i) {
      if (!this.isDigits(i)) return i;
      var p = this.text(i).split("."), next = i + 1;
      if (p.length !== 3) {
        var sign = this.text(i + 1);
        if (p.length !== 1 || !this.isDigits(i + 2) || !this.isDigits(i + 4) || sign !== this.text(i + 3)
            || sign !== "/" && sign !== "-") return i;
        for (var k = 1; k <= 4; k++) if (!this.glued(i + k)) return i;
        p = [p[0], this.text(i + 2), this.text(i + 4)];
        next = i + 5;
      }
      var yearFirst = p[0].length === 4 && p[1].length <= 2 && p[2].length <= 2;
      if (!yearFirst && !(p[0].length <= 2 && p[1].length <= 2 && p[2].length === 4)) return i;
      var day = yearFirst ? p[2] : p[0], year = yearFirst ? p[0] : p[2], month = p[1];
      if (+month > 12 && +day <= 12) { var t = day; day = month; month = t; }
      if (!(+month >= 1 && +month <= 12 && +day >= 1 && +day <= 31)) return i;
      this.add(day, +day, +month, i, next - 1);
      this.add(year, +year, +month, i, next - 1);
      return next;
    },
    wordValue: function (i) {
      var t = this.tokens[i];
      return t && t.type === "w" && D.numbers.has(t.text) ? D.numbers.get(t.text) : null;
    },
    simple: function (i) {
      if (this.isDigits(i)) {
        var d = this.text(i);
        return [d.indexOf(".") === d.lastIndexOf(".") ? +d : NaN, i + 1];
      }
      var v = this.wordValue(i);
      if (v === null) return null;
      if (v >= 20 && v <= 90 && v % 10 === 0) {
        var k = this.text(i + 1) === "-" ? i + 2 : i + 1, ones = this.wordValue(k);
        if (ones !== null && ones >= 1 && ones <= 9 && ones % 1 === 0) return [v + ones, k + 1];
      }
      return [v, i + 1];
    },
    multiplier: function (i) {
      var t = this.tokens[i];
      if (!t || t.type !== "w" || t.text === "k" && !this.glued(i)) return 0;
      return D.multipliers.get(t.text) || 0;
    },
    number: function (i) {
      var first = this.simple(i);
      if (!first) return i;
      var n = this.add(this.isDigits(i) ? this.text(i) : null, first[0], 0, i, i), j = first[1], last = 0;
      while (this.multiplier(j) > 0) { last = this.multiplier(j); n.value *= last; n.scaled = true; j++; }
      while (n.scaled) {
        var k = this.text(j) === "and" ? j + 1 : j, more = this.simple(k);
        if (!more) break;
        var by = this.multiplier(more[1]);
        if (by > 0 && by < last) { n.value += more[0] * by; last = by; j = more[1] + 1; continue; }
        if (last === 100 && n.text === null && !this.isDigits(k) && more[0] < 100) { n.value += more[0]; j = more[1]; }
        break;
      }
      if (this.text(j) === "(" && this.text(j + 2) === ")") {
        var again = this.simple(j + 1);
        if (again && again[1] === j + 2 && again[0] === n.value) {
          if (n.text === null && this.isDigits(j + 1)) n.text = this.text(j + 1);
          j += 3;
        }
      }
      n.to = j - 1;
      return j;
    },
    money: function (i) {
      var t = this.tokens[i], m = t && t.type !== "x" && D.measures.get(t.text);
      return m && m.startsWith("MONEY:") ? m : null;
    },
    timeUnit: function (i) {
      var t = this.tokens[i], m = t && t.type === "w" && D.measures.get(t.text);
      return m && m.startsWith("TIME:") ? m.slice(5) : null;
    },
    measureAt: function (i) {
      var t = this.tokens[i];
      if (!t || t.type === "x" || t.type === "n") return null;
      if (t.text === "basis" && this.is(D.point, i + 1)) return ["PERCENT:BP", i + 2];
      if (D.percentage.has(t.text)) return this.is(D.point, i + 1) ? ["PERCENT:PP", i + 2] : null;
      if (D.square.has(t.text)) {
        var k = this.text(i + 1) === "." ? i + 2 : i + 1, of = D.measures.get(this.text(k));
        return of && of.startsWith("LENGTH:") ? ["AREA:" + of.slice(7), k + 1] : null;
      }
      var perCent = t.text === "per" && this.text(i + 1) === "cent";
      var m = perCent ? "PERCENT:PCT" : D.measures.get(t.text), next = perCent ? i + 2 : i + 1;
      if (!m) return null;
      return m === "PERCENT:PCT" && this.is(D.point, next) ? ["PERCENT:PP", next + 1] : [m, next];
    },
    rateAt: function (i, afterNumber) {
      var t = this.tokens[i];
      if (!t || t.type === "x" || t.type === "n") return null;
      if (t.text === "/" || D.each.has(t.text) || afterNumber && D.eachAfter.has(t.text)) return this.timeUnit(i + 1);
      var rate = D.rates.get(t.text), before = this.text(i - 1) === "-" ? i - 2 : i - 1;
      return !rate || this.is(D.half, before) ? null : rate;
    },
    findMeasures: function () {
      var claimed = -1, self = this;
      this.nums.forEach(function (n) {
        if (n.month > 0) return;
        var p = n.from - 1;
        if (DASH.has(self.text(p)) && self.glued(n.from) && !self.isDigits(p - 1) && (!self.glued(p) || self.money(p - 1))) {
          n.minus = true; p--;
        } else if (self.is(D.minus, p)) { n.minus = true; p--; }
        if (self.text(p) === "." && self.money(p - 1)) p--;
        if (p > claimed && self.money(p)) {
          n.measure = self.money(p);
          n.from = p;
          if (DASH.has(self.text(p - 1)) && self.glued(p) && !self.glued(p - 1) && !self.isDigits(p - 2)) n.minus = true;
        }
        var k = n.to + 1;
        if (DASH.has(self.text(k)) && self.measureAt(k + 1)) k++;
        var skip = k;
        while (skip < k + 2 && self.is(D.between, skip)) skip++;
        if (skip > k && self.measureAt(skip)) k = skip;
        var m = self.measureAt(k);
        if (m && (!n.measure || m[0].startsWith("MONEY:"))) {
          if (!n.measure) n.measure = m[0];
          n.to = m[1] - 1;
          claimed = n.to;
        }
        k = n.to + 1;
        if (self.text(k) === "/" && self.text(k + 1) === "-") k += 2;
        var rate = self.rateAt(k, true);
        if (!rate && (self.text(k) === "(" || self.text(k) === ",")) rate = self.rateAt(++k, false);
        else if (!rate && n.measure && !isTime(n)) {
          var money = n.measure.startsWith("MONEY:"), t = self.text(k), dotted = t + self.text(k + 1) + self.text(k + 2);
          if (self.timeUnit(k)) rate = self.timeUnit(k);
          else if (t === "pa" || dotted === "p.a") rate = "Y";
          else if (money && (t === "pm" || dotted === "p.m")) rate = "M";
        }
        if (rate) n.rate = rate;
      });
    },
    ranges: function () {
      for (var i = 0; i + 1 < this.nums.length; i++) {
        var a = this.nums[i], b = this.nums[i + 1];
        if (b.from !== a.to + 2 || a.month > 0 || b.month > 0) continue;
        if (!DASH.has(this.text(a.to + 1)) && !this.is(D.range, a.to + 1)) continue;
        if (!a.measure && b.measure) a.measure = b.measure;
        else if (!b.measure && a.measure) b.measure = a.measure;
      }
    },
    numAt: function (i) {
      return this.nums.find(function (n) { return n.from === i && n.to === i; }) || null;
    },
    findMonths: function () {
      for (var i = 0; i < this.tokens.length; i++) {
        var month = this.tokens[i].type === "w" ? D.months.get(this.text(i)) : 0;
        if (!month) continue;
        var before = this.text(i - 1), after = this.text(i + 1);
        var day = this.numAt(before === "of" || before === "-" ? i - 2 : i - 1);
        if (day && isDay(day)) day.month = month;
        var right = after === "-" || after === "," ? i + 2 : i + 1, next = this.numAt(right);
        if (next && isDay(next) && !day) {
          next.month = month;
          next = this.numAt(this.text(right + 1) === "," ? right + 2 : right + 1);
        }
        if (next && next.text !== null && next.text.length === 4 && next.text.indexOf(".") < 0) next.month = month;
      }
    },
    denied: function (n) {
      if (this.text(n.from - 1) === "not" || this.text(n.from - 1) === "t" && this.text(n.from - 3).endsWith("n")) return true;
      if (!this.is(D.not, n.to + 1)) return false;
      var next = this.tokens[n.to + 2];
      return !next || next.type === "s" || this.is(D.is, n.to + 2);
    }
  };
  function isTime(n) { return !!n.measure && n.measure.startsWith("TIME:"); }
  function isDay(n) { return n.text !== null && n.text.indexOf(".") < 0 && n.value >= 1 && n.value <= 31; }

  function near(a, b) { return Math.abs(a - b) <= 1e-9 * Math.max(1, Math.abs(a), Math.abs(b)); }
  function sameTime(a, b) {
    if (!isTime(a) || !isTime(b)) return false;
    var length = { "TIME:Y": 12, "TIME:W": 7 * 24 * 60, "TIME:D": 24 * 60, "TIME:H": 60 };
    function long(n) { return n.measure === "TIME:M" || n.measure === "TIME:Y"; }
    return long(a) === long(b) && near(a.value * (length[a.measure] || 1), b.value * (length[b.measure] || 1));
  }
  function sameNumber(a, b) {
    if (isNaN(a.value) || isNaN(b.value)) return a.text !== null && a.text === b.text;
    if (sameTime(a, b)) return true;
    if (!a.measure && !b.measure && a.text !== null && b.text !== null && !a.scaled && !b.scaled) {
      return a.text.replace(/^0+(?=[0-9])/, "") === b.text.replace(/^0+(?=[0-9])/, "");
    }
    return near(a.value, b.value) || !a.measure && !a.scaled && near(a.raw, b.raw);
  }
  function conflict(a, inA, b, inB) {
    if (a.measure && b.measure && a.measure !== b.measure && !sameTime(a, b)) return true;
    if (a.month > 0 && b.month > 0 && a.month !== b.month) return true;
    if (a.minus !== b.minus && !(a.minus ? inB : inA).less) return true;
    if (b.denied && !inA.not || a.denied && !inB.not) return true;
    if (isTime(a) || a.month > 0) return false;
    var rates = inA.ratesOf(a), others = inB.ratesOf(b);
    return rates.length > 0 && others.length > 0 && !rates.some(function (x) { return others.indexOf(x) >= 0; });
  }
  function isIn(n, a, b) {
    return b.nums.some(function (m) { return sameNumber(n, m) && !conflict(n, a, m, b); });
  }
  function numbersAgree(a, b) { return a.required().every(function (n) { return isIn(n, a, b); }); }
  function inventsFigure(a, others) {
    return a.required().some(function (n) {
      return (n.measure || n.month > 0) && !others.some(function (o) { return isIn(n, a, o); });
    });
  }

  function wordList(s) { var t = plain(s); return t ? t.split(" ") : []; }
  function containsReworded(answer, answerText, sentence, sentenceText) {
    if (answer.tokens.some(function (t) { return t.type === "x"; })) return false;
    if (answer.required().length) return numbersAgree(answer, sentence);
    var there = wordList(sentenceText);
    var list = wordList(answerText).filter(function (w) { return !SMALL.has(w) && !D.titles.has(w); });
    return list.length > 0 && list.every(function (w) {
      return D.numbers.has(w) && sentence.nums.some(function (n) { return near(n.value, D.numbers.get(w)); })
        || hasSimilar(there, w);
    });
  }

  function spelling(w) {
    var t = w.replace(/ee/g, "i").replace(/oo/g, "u").replace(/w/g, "v").replace(/\u093C/g, "")
      .replace(/\u0901/g, "\u0902").replace(/\u0940/g, "\u093F").replace(/\u0942/g, "\u0941"), out = "";
    for (var i = 0; i < t.length; i++) {
      var c = t[i], before = out ? out[out.length - 1] : " ";
      if (c >= "a" && c <= "z" && c === before) continue;
      if (c === "h" && before >= "b" && before <= "z" && "aeiouh".indexOf(before) < 0) continue;
      out += c;
    }
    return out;
  }
  function similar(a, b) {
    if (a === b || spelling(a) === spelling(b)) return true;
    if (a.length === 1 || b.length === 1) return !digit(a[0]) && a[0] === b[0];
    var longer = a.length > b.length ? a : b, shorter = longer === a ? b : a;
    if (shorter.length < 3 || digit(a[0]) || !longer.startsWith(shorter)) return false;
    return D.endings.has(longer.slice(shorter.length));
  }
  function hasSimilar(list, w) { return list.some(function (x) { return similar(x, w); }); }
  function capital(w) { return /^\p{Lu}/u.test(w); }
  function names(text) {
    var s = String(text == null ? "" : text).normalize("NFC"), out = [], run = [], last = "", i = 0;
    function close() { if (run.length) out.push(run); run = []; }
    while (i < s.length) {
      var c = charAt(s, i);
      if (wordChar(c)) {
        var raw = s.slice(i, wordEnd(s, i));
        i += raw.length;
        last = basic(raw);
        if (D.titles.has(last)) continue;
        if (capital(raw) && !SMALL.has(last) && !D.months.has(last) && !D.measures.has(last) && !D.rates.has(last)) run.push(last);
        else close();
      } else {
        i += c.length;
        var initial = c === "." && (last.length === 1 || D.titles.has(last));
        if (" \t\r\n\u00A0\u202F-'\u2019".indexOf(c) < 0 && !initial) close();
      }
    }
    close();
    return out;
  }
  function capitalNameDiffers(answer, sentence, question) {
    var there = names(sentence), asked = new Set();
    (String(question).normalize("NFC").match(/[\p{L}\p{M}\p{N}]+/gu) || []).forEach(function (w) {
      if (!capital(w)) asked.add(basic(w));
    });
    return names(answer).some(function (run) {
      var name = run.filter(function (w) { return !asked.has(w); }), shared = false, fits = false;
      if (name.length < 2) return false;
      there.forEach(function (other) {
        var inOther = name.filter(function (w) { return hasSimilar(other, w); }).length;
        var inName = other.filter(function (w) { return hasSimilar(name, w); }).length;
        if (inOther > 0) shared = true;
        if (inOther === name.length || inOther > 0 && inName === other.length) fits = true;
      });
      return shared && !fits;
    });
  }
  function askedNameDiffers(answer, sentence, question) {
    var asked = new Set(wordList(question));
    if (!Array.from(asked).some(function (w) { return WHO.has(w) || D.asksName.has(w); })) return false;
    function couldBeName(w) { return !SMALL.has(w) && !D.not.has(w) && !asked.has(w) && !digit(w[0]); }
    function untitled(t) { return wordList(t).filter(function (w) { return !D.titles.has(w); }); }
    var a = untitled(answer), s = untitled(sentence);
    if (a.filter(couldBeName).length > 4) return false;
    return a.some(function (w, i) {
      if (!couldBeName(w) || hasSimilar(s, w)) return false;
      return [-1, 1].some(function (side) {
        var beside = a[i + side];
        if (beside === undefined || !couldBeName(beside)) return false;
        return s.some(function (there, p) {
          return s[p + side] !== undefined && similar(s[p + side], beside) && couldBeName(there) && !hasSimilar(a, there);
        });
      });
    });
  }
  function nameDiffers(answer, sentence, question) {
    return (/\p{Lu}/u.test(String(answer)) ? capitalNameDiffers : askedNameDiffers)(String(answer), sentence, question);
  }

  function isNot(w, i) {
    if (w[i] === "no") return i + 1 >= w.length || !digit(w[i + 1][0]);
    return D.not.has(w[i]) || w[i] === "t" && i > 0 && w[i - 1].endsWith("n");
  }
  function nots(w, from, to) {
    var n = 0;
    for (var i = from; i <= to; i++) if (isNot(w, i)) n++;
    return n;
  }
  function edge(w, i, step) {
    var n = 0;
    while (i >= 0 && i < w.length && isNot(w, i)) { n++; i += step; }
    return n;
  }
  /** The closest run of words in the longer text, and whether both turn around ("not") equally often. */
  function place(part, whole) {
    var p = [], w = [], i, j;
    for (i = 0; i < part.length; i++) if (!isNot(part, i)) p.push(i);
    for (i = 0; i < whole.length; i++) if (!isNot(whole, i)) w.push(i);
    if (!p.length || !w.length) return null;
    var cost = new Array(w.length + 1).fill(0), start = cost.map(function (_, k) { return k; });
    for (i = 1; i <= p.length; i++) {
      var c = [i], s = [0];
      for (j = 1; j <= w.length; j++) {
        c[j] = cost[j - 1] + (part[p[i - 1]] === whole[w[j - 1]] ? 0 : 1);
        s[j] = start[j - 1];
        if (cost[j] + 1 < c[j] || cost[j] + 1 === c[j] && start[j] > s[j]) { c[j] = cost[j] + 1; s[j] = start[j]; }
        if (c[j - 1] + 1 < c[j] || c[j - 1] + 1 === c[j] && s[j - 1] > s[j]) { c[j] = c[j - 1] + 1; s[j] = s[j - 1]; }
      }
      cost = c; start = s;
    }
    var end = 0;
    for (j = 1; j <= w.length; j++) if (cost[j] < cost[end]) end = j;
    if (start[end] >= end) return null;
    var from = w[start[end]], to = w[end - 1] + 1, first = p[0], last = p[p.length - 1];
    return { from: from, to: to, sameInside: nots(part, first, last) === nots(whole, from, to - 1),
      sameEnds: first <= edge(whole, from - 1, -1) && part.length - 1 - last <= edge(whole, to, 1),
      changed: cost[end] / p.length, words: p.length };
  }
  function notDiffers(answer, sentence) {
    var p = place(wordList(answer), wordList(sentence));
    return !!p && p.words >= 3 && p.changed <= 0.25 && !p.sameInside;
  }

  function Desk(text) {
    var self = this;
    this.sentences = []; this.norm = []; this.words = []; this.all = []; this.sentenceOf = []; this.reads = [];
    sentences(text).forEach(function (s) {
      var n = plain(s);
      if (!n) return;
      self.sentences.push(s); self.norm.push(n); self.words.push(wordSet(n));
      n.split(" ").forEach(function (w) { self.all.push(w); self.sentenceOf.push(self.sentences.length - 1); });
    });
    this.whole = " " + plain(text) + " ";
  }
  Desk.prototype.quoteScore = function (quote) {
    var q = plain(quote);
    if (!q) return 0;
    if (this.whole.indexOf(" " + q + " ") >= 0) return 1;
    if (q.length < MIN_FUZZY) return 0;
    var qWords = q.split(" "), qSet = new Set(qWords), ranked = [], k = 0;
    for (var i = 0; i < this.norm.length; i++) {
      var pair = [this.norm[i]];
      if (i + 1 < this.norm.length) pair.push(this.norm[i] + " " + this.norm[i + 1]);
      pair.forEach(function (c) {
        var set = new Set(c.split(" ")), hit = 0;
        qSet.forEach(function (w) { if (set.has(w)) hit++; });
        if (hit / qSet.size >= 0.5) ranked.push({ o: hit / qSet.size, i: k, c: c });
        k++;
      });
    }
    ranked.sort(function (x, y) { return y.o - x.o || x.i - y.i; });
    var best = 0;
    ranked.slice(0, MAX_CANDIDATES).forEach(function (r) {
      if (best >= 0.999) return;
      best = Math.max(best, similarity(q, r.c));
      var cw = r.c.split(" ");
      if (cw.length <= qWords.length) return;
      for (var size = Math.max(1, qWords.length - 1); size <= qWords.length + 1; size++) {
        for (var s = 0; s + size <= cw.length; s++) best = Math.max(best, similarity(q, cw.slice(s, s + size).join(" ")));
      }
    });
    return best >= 0.999 ? 1 : best;
  };
  Desk.prototype.matches = function (question) {
    var self = this, n = this.words.length, score = new Array(n).fill(0), total = 0, small = new Set(W.small);
    wordSet(question).forEach(function (w) {
      if (small.has(w)) return;
      var hits = [];
      for (var i = 0; i < n; i++) if (hasWord(self.words[i], w)) hits.push(i);
      var weight = Math.log((n + 1) / (hits.length + 1)) + 0.1;
      total += weight;
      hits.forEach(function (i) { score[i] += weight; });
    });
    return total > 0 ? score.map(function (x) { return x / total; }) : score;
  };
  Desk.prototype.quoted = function (q) {
    var out = [], padded = " " + q + " ", i;
    for (i = 0; i < this.norm.length; i++) {
      var s = " " + this.norm[i] + " ";
      if (s.indexOf(padded) >= 0 || (s.length > 12 && padded.indexOf(s) >= 0)) out.push(i);
    }
    if (out.length) return out;
    var words = wordSet(q), best = -1, bestShare = 0;
    for (i = 0; i < this.words.length; i++) {
      var hit = 0, set = this.words[i];
      words.forEach(function (w) { if (set.has(w)) hit++; });
      var share = hit / Math.max(words.size, set.size);
      if (share > bestShare) { bestShare = share; best = i; }
    }
    return best < 0 ? [] : [best];
  };
  function contains(set, answer) {
    var words = 0, hits = 0, numbers = false, ok = true;
    wordSet(answer).forEach(function (w) {
      if (/\d/.test(w)) { numbers = true; if (!set.has(w)) ok = false; }
      else { words++; if (set.has(w)) hits++; }
    });
    return ok && (numbers || (words > 0 && hits >= Math.ceil(words * 0.6)));
  }
  Desk.prototype.read = function (i) {
    return this.reads[i] || (this.reads[i] = new Read(this.sentences[i]));
  };
  /** The whole sentences that hold words from..to-1 of the document. */
  Desk.prototype.passage = function (from, to) {
    return this.sentences.slice(this.sentenceOf[from], this.sentenceOf[to - 1] + 1).join(" ");
  };
  /** True if the quote keeps the document's numbers, units, names and "not". Small copying slips are fine. */
  Desk.prototype.quoteAgrees = function (quote) {
    var words = plain(quote).split(" "), said = new Read(quote), exact = false, all = this.all;
    for (var from = 0; from + words.length <= all.length; from++) {
      if (!words.every(function (w, k) { return all[from + k] === w; })) continue;
      exact = true;
      if (numbersAgree(said, new Read(this.passage(from, from + words.length)))) return true;
    }
    if (exact) return false;
    var p = place(words, all);
    if (!p) return true;
    var passage = this.passage(p.from, p.to);
    return p.sameInside && p.sameEnds && numbersAgree(said, new Read(passage)) && !nameDiffers(quote, passage, "");
  };
  /** Returns {reason, sentence}: the same reason codes as the Java version. */
  Desk.prototype.check = function (question, answer, quote) {
    var m = this.matches(question), best = -1, i, self = this;
    for (i = 0; i < m.length; i++) if (best < 0 || m[i] > m[best]) best = i;
    function at(reason, i) { return { reason: reason, sentence: i >= 0 ? self.sentences[i] : null }; }
    if (!plain(answer)) return at("NO_ANSWER", -1);
    var a = basic(answer);
    var copied = plain(answer).length >= 20 && this.whole.indexOf(" " + plain(answer) + " ") >= 0;
    if (!copied && W.notFound.some(function (p) { return a.indexOf(basic(p)) >= 0; })) {
      var asked = wordList(question), miss = -1;
      var anySentence = asked.some(function (w) { return WHO.has(w); }) || D.yesNo.has(asked[0]);
      for (i = 0; i < m.length; i++) {
        if ((anySentence || /\d/.test(this.norm[i])) && (miss < 0 || m[i] > m[miss])) miss = i;
      }
      if (miss >= 0 && m[miss] >= MIN_MATCH) return at("MISSED_SENTENCE", miss);
      var known = [new Read(question)].concat(this.sentences.map(function (_, i) { return self.read(i); }));
      return at(inventsFigure(new Read(answer), known) ? "ANSWER_NOT_IN_QUOTE" : "PASSED_NOT_FOUND", -1);
    }
    var q = plain(quote);
    if (!q || this.quoteScore(quote) < QUOTE_THRESHOLD) return at("QUOTE_NOT_IN_DOCUMENT", -1);
    var picked = -1, list = this.quoted(q), said = new Read(answer);
    var holding = list.filter(function (i) { return contains(self.words[i], plain(answer)); });
    if (!holding.length) {
      holding = list.filter(function (i) { return containsReworded(said, answer, self.read(i), self.sentences[i]); });
    }
    holding.sort(function (x, y) { return m[y] - m[x]; });   // the best fit first
    if (holding.length) picked = holding[0];
    if (picked < 0) return at("ANSWER_NOT_IN_QUOTE", list.length ? list[0] : -1);
    if (m[picked] < MIN_MATCH) return at("QUOTE_OFF_TOPIC", picked);
    if (m[best] - m[picked] >= CLEARLY_BETTER) return at("BETTER_SENTENCE", best);
    if (!this.quoteAgrees(quote)) return at("QUOTE_CHANGED", picked);
    var reason = null, where = picked;
    for (var h = 0; h < holding.length; h++) {
      i = holding[h];
      if (m[i] < MIN_MATCH || m[best] - m[i] >= CLEARLY_BETTER) continue;
      var r = !numbersAgree(said, this.read(i)) ? "NUMBER_OR_UNIT_DIFFERS"
        : nameDiffers(answer, this.sentences[i], question) || notDiffers(answer, this.sentences[i]) ? "ANSWER_NOT_IN_QUOTE" : "PASSED";
      if (r === "PASSED") return at(r, i);
      if (!reason) { reason = r; where = i; }
    }
    return at(reason, where);
  };
  root.BTL_DESK = Desk;
})(typeof window === "undefined" ? globalThis : window);
