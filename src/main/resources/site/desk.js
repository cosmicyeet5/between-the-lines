// The fact-check desk in the browser. Same rules as btl.desk.FactCheckDesk; word lists come from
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
  function sentences(text) {
    var out = [];
    String(text).split(/\n\s*\n/).forEach(function (p) {
      p.replace(/([.?!\u0964])\s+/g, "$1\u0001").split("\u0001").forEach(function (s) { if (s.trim()) out.push(s.trim()); });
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

  function Desk(text) {
    var self = this;
    this.sentences = []; this.norm = []; this.words = [];
    sentences(text).forEach(function (s) {
      var n = plain(s);
      if (!n) return;
      self.sentences.push(s); self.norm.push(n); self.words.push(wordSet(n));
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
  /** Returns {reason, sentence}: the same reason codes as the Java version. */
  Desk.prototype.check = function (question, answer, quote) {
    var m = this.matches(question), best = -1, i, self = this;
    for (i = 0; i < m.length; i++) if (best < 0 || m[i] > m[best]) best = i;
    function at(reason, i) { return { reason: reason, sentence: i >= 0 ? self.sentences[i] : null }; }
    if (!plain(answer)) return at("NO_ANSWER", -1);
    var a = basic(answer);
    var copied = plain(answer).length >= 20 && this.whole.indexOf(" " + plain(answer) + " ") >= 0;
    if (!copied && W.notFound.some(function (p) { return a.indexOf(basic(p)) >= 0; })) {
      var person = Array.from(wordSet(question)).some(function (w) { return W.who.indexOf(w) >= 0; }), miss = -1;
      for (i = 0; i < m.length; i++) {
        if ((person || /\d/.test(this.norm[i])) && (miss < 0 || m[i] > m[miss])) miss = i;
      }
      return miss >= 0 && m[miss] >= MIN_MATCH ? at("MISSED_SENTENCE", miss) : at("PASSED_NOT_FOUND", -1);
    }
    var q = plain(quote);
    if (!q || this.quoteScore(quote) < QUOTE_THRESHOLD) return at("QUOTE_NOT_IN_DOCUMENT", -1);
    var picked = -1, list = this.quoted(q);
    list.forEach(function (i) { if (contains(self.words[i], plain(answer)) && (picked < 0 || m[i] > m[picked])) picked = i; });
    if (picked < 0) return at("ANSWER_NOT_IN_QUOTE", list.length ? list[0] : -1);
    if (m[picked] < MIN_MATCH) return at("QUOTE_OFF_TOPIC", picked);
    if (m[best] - m[picked] >= CLEARLY_BETTER) return at("BETTER_SENTENCE", best);
    return at("PASSED", picked);
  };
  root.BTL_DESK = Desk;

  // ---------------------------------------------------------------- the page
  if (typeof document === "undefined") return;
  var form = document.getElementById("desk-form");
  if (!form) return;
  var out = document.getElementById("desk-out");
  var examples = JSON.parse(document.getElementById("desk-examples").textContent);
  var picks = Array.prototype.slice.call(document.querySelectorAll("[data-example]"));
  function run() {
    var f = form.elements;
    if (!f.doc.value.trim() || !f.question.value.trim()) {
      out.className = "stamp"; out.textContent = "";
      add("p", "verdict", "Add a document and a question first.");
      return;
    }
    var r = new Desk(f.doc.value).check(f.question.value, f.answer.value, f.quote.value);
    var pass = r.reason.indexOf("PASSED") === 0;
    out.className = "stamp " + (pass ? "pass" : "hold"); out.textContent = "";
    add("p", "big", pass ? "Print it" : "Hold it");
    add("p", "verdict", W.reasons[r.reason] + ".");
    if (r.sentence) add("p", "proofline", "\u201c" + r.sentence + "\u201d");
  }
  function add(tag, cls, text) {
    var e = document.createElement(tag); e.className = cls; e.textContent = text; out.appendChild(e);
  }
  function load(i) {
    var x = examples[i], f = form.elements;
    f.doc.value = x.doc; f.question.value = x.question; f.answer.value = x.answer; f.quote.value = x.quote;
    picks.forEach(function (p, k) { p.setAttribute("aria-pressed", String(k === i)); });
    run();
  }
  picks.forEach(function (p, i) { p.addEventListener("click", function () { load(i); }); });
  form.addEventListener("submit", function (e) { e.preventDefault(); run(); out.scrollIntoView({ block: "nearest" }); });
  form.addEventListener("input", function () { picks.forEach(function (p) { p.setAttribute("aria-pressed", "false"); }); });
  if (examples.length) load(0);
})(typeof window === "undefined" ? globalThis : window);
