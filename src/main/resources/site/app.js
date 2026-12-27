// The prototype page. Saved answers come from /data; the checker (desk.js) runs here, in the browser.
// When "run.bat ui" serves this page, <body data-live="token"> is filled in and a live AI can be asked too.
(function () {
  "use strict";
  var boot = JSON.parse(document.getElementById("boot").textContent);
  var token = document.body.getAttribute("data-live");
  var $ = function (id) { return document.getElementById(id); };
  var files = {}, own = false, current = null, turn = 0, timer = null;

  // ---------------------------------------------------------------- small helpers
  function el(tag, cls, text) {
    var e = document.createElement(tag);
    if (cls) e.className = cls;
    if (text != null) e.textContent = text;
    return e;
  }
  function add(parent) {
    for (var i = 1; i < arguments.length; i++) if (arguments[i]) parent.appendChild(arguments[i]);
    return parent;
  }
  function clear(e) { while (e.firstChild) e.removeChild(e.firstChild); return e; }
  function option(select, value, text) { var o = el("option", "", text); o.value = value; select.appendChild(o); return o; }
  function isNotFound(a) { return /^\W*not[_ ]found\W*$/i.test(a || ""); }
  function nice(a) { return isNotFound(a) ? "It\u2019s not in the document" : a && a.trim() ? a : "(no answer)"; }
  function isLive(ai) { return ai.indexOf("live:") === 0; }

  // ---------------------------------------------------------------- the checks, in plain words
  var CHECKS = ["Is the quote in the document?", "Does that sentence give this answer?", "Is that sentence about the question?"];
  var FAILS_AT = { QUOTE_NOT_IN_DOCUMENT: 0, ANSWER_NOT_IN_QUOTE: 1, QUOTE_OFF_TOPIC: 2, BETTER_SENTENCE: 2 };
  function check(desk, question, a) {
    var r = desk.check(question, a.answer, a.quote);
    r.ok = r.reason === "PASSED" || r.reason === "PASSED_NOT_FOUND";
    return r;
  }
  function checkList(r) {
    var ul = el("ul", "checks");
    function line(state, text) {
      var words = { yes: "Yes", no: "No", na: "Not checked" };
      add(ul, add(el("li", state), el("span", "q", text), el("b", "", words[state])));
    }
    if (r.reason === "NO_ANSWER") line("no", "Did the AI give an answer?");
    else if (r.reason === "PASSED_NOT_FOUND" || r.reason === "MISSED_SENTENCE") {
      line(r.ok ? "yes" : "no", "We searched the document too. Is the answer really missing?");
    } else {
      var bad = r.ok ? 3 : FAILS_AT[r.reason];
      CHECKS.forEach(function (c, i) { line(i < bad ? "yes" : i === bad ? "no" : "na", c); });
    }
    return ul;
  }
  function why(r) {
    if (r.reason === "MISSED_SENTENCE") return "This sentence looks like it has the answer: \u201c" + r.sentence + "\u201d";
    if (r.reason === "BETTER_SENTENCE") return "Another sentence fits better: \u201c" + r.sentence + "\u201d";
    if (r.reason === "ANSWER_NOT_IN_QUOTE" && r.sentence) return "The document really says: \u201c" + r.sentence + "\u201d";
    if (r.reason === "QUOTE_OFF_TOPIC") return "The quote is real, but it is about something else.";
    return "";
  }

  // ---------------------------------------------------------------- the result
  function step(n, title) {
    var s = el("section", "step"), h = el("h2");
    add(h, el("span", "", String(n)), document.createTextNode(title));
    return add(s, h);
  }
  function said(a, lang) {
    var box = el("div", "said"), p = el("p", "answer", nice(a.answer));
    if (lang && !isNotFound(a.answer)) p.lang = lang;
    add(box, p);
    if (a.quote && a.quote.trim()) {
      var q = el("p", "quote", "\u201c" + a.quote.trim() + "\u201d");
      if (lang) q.lang = lang;
      add(box, el("p", "small", "Its proof:"), q);
    } else if (!isNotFound(a.answer)) add(box, el("p", "small", "It gave no proof."));
    return box;
  }
  /** x: {text, question, answer, again?, truth?, right?, note?, lang?} */
  function show(x) {
    var desk = new window.BTL_DESK(x.text), out = clear($("result")), first = check(desk, x.question, x.answer);
    var second = !first.ok && x.again ? check(desk, x.question, x.again) : null;
    var final = first.ok ? x.answer : second && second.ok ? x.again : null, n = own ? 1 : 2;

    var s = step(n++, "What the AI answered");
    if (own) add(s, el("p", "small", "Question: " + x.question));
    add(out, add(s, said(x.answer, x.lang), x.note ? el("p", "small", x.note) : null));

    s = add(step(n++, "What our checker found"), checkList(first));
    if (why(first)) add(s, el("p", "why", why(first)));
    if (second) {
      add(s, el("h3", "", "So we asked the AI again, with only the best-matching parts"), said(x.again, x.lang), checkList(second));
      if (why(second)) add(s, el("p", "why", why(second)));
    }
    add(out, s);

    s = step(n, "What you see");
    var box = el("div", "verdict " + (final ? "pass" : "stop"));
    add(box, el("p", "big", final ? nice(final.answer) : "Stopped"),
      el("p", "", final ? (isNotFound(final.answer) ? "We searched the document and agree." : "The proof holds up.") : "We couldn\u2019t confirm this answer. Please check the document yourself."));
    add(out, add(s, box, x.truth == null ? null : truth(x, final, second)));
    mark(x.text, x.lang, first, second);
  }
  function truth(x, final, second) {
    var p = el("p", "truth"), t = x.truth ? "The right answer is " + x.truth + "." : "The document never says this.", end = "";
    if (x.right != null) {
      if (final) {
        var good = second ? x.again.right : x.right;
        end = good ? (x.right ? " The AI was right." : " The second try fixed it.") : " The checker missed this mistake.";
      } else end = x.right ? " The AI was right, so this was a false alarm." : " The AI was wrong, and the checker stopped it.";
    }
    return add(p, el("b", "", "The truth: "), document.createTextNode(t + end));
  }
  function message(text, cls) { add(clear($("result")), el("p", "box " + (cls || ""), text)); }

  // ---------------------------------------------------------------- the document
  function mark(text, lang, first, second) {
    var pane = clear($("text")), r = second && second.sentence ? second : first, s = r.sentence, at = s ? text.indexOf(s) : -1, hit = null;
    pane.lang = lang || "";
    var pos = 0;
    text.split(/(\n\s*\n)/).forEach(function (part) {
      if (part.trim()) {
        var p = el("p"), from = at - pos;
        if (at >= pos && at < pos + part.length) {
          hit = el("mark", r.ok ? "pass" : "stop", part.substr(from, s.length));
          add(p, document.createTextNode(part.slice(0, from)), hit, document.createTextNode(part.slice(from + s.length)));
        } else p.textContent = part;
        pane.appendChild(p);
      }
      pos += part.length;
    });
    $("page").hidden = !text.trim();
    $("page-hint").textContent = hit ? (r.ok ? "The proof is marked in green." : "The sentence that failed the check is marked in red.") : "";
    pane.scrollTop = hit ? Math.max(0, hit.offsetTop - 90) : 0;
  }

  // ---------------------------------------------------------------- test documents
  function load(name) {
    if (files[name]) return Promise.resolve(files[name]);
    return fetch("/data/" + name + ".json").then(function (r) {
      if (!r.ok) throw new Error("HTTP " + r.status);
      return r.json();
    }).then(function (j) { files[name] = j; return j; });
  }
  function refresh(wanted) {
    var mine = ++turn, name = $("doc").value + "-" + $("lang").value;
    stopClock();
    load(name).then(function (f) {
      if (mine !== turn || own) return;
      current = f;
      models(f);
      questions(f, wanted);
    }).catch(function () {
      if (mine === turn && !own) message("Couldn\u2019t load this document. Check your connection and try again.", "stop");
    });
  }
  /** Not every AI was tested on every document, so the list follows the document. */
  function models(f) {
    var before = $("model").value, sel = clear($("model")), saved = el("optgroup");
    saved.label = "Saved answers from our tests";
    Object.keys(boot.models).forEach(function (m) { if (f.answers[m]) option(saved, m, boot.models[m]); });
    add(sel, saved);
    if (live.length) {
      var g = el("optgroup");
      g.label = "Ask live";
      live.forEach(function (a) { option(g, "live:" + a.id, a.name); });
      add(sel, g);
    }
    var keep = Array.prototype.some.call(sel.options, function (o) { return o.value === before; });
    if (keep) sel.value = before; else sel.selectedIndex = 0;
  }
  function questions(f, wanted) {
    var ai = $("model").value, box = clear($("questions")), lang = $("lang").value, desk = isLive(ai) ? null : new window.BTL_DESK(f.text);
    f.questions.forEach(function (q) {
      var b = el("button", "", ""), t = el("span", "", q.text), a = desk && f.answers[ai][q.id];
      t.lang = lang;
      b.type = "button";
      b.setAttribute("aria-pressed", "false");
      add(b, t);
      if (a) {
        var ok = check(desk, q.text, a).ok, fixed = !ok && a.again && check(desk, q.text, a.again).ok;
        add(b, el("i", ok || fixed ? "pass" : "stop", ok ? "Passed" : fixed ? "Second try" : "Stopped"));
      }
      b.addEventListener("click", function () { pick(f, q, b); });
      b.setAttribute("data-q", q.id);
      box.appendChild(b);
    });
    var start = box.querySelector('[data-q="' + (wanted || f.questions[0].id) + '"]') || box.firstChild;
    if (isLive(ai)) {
      message("Pick a question to ask " + $("model").selectedOptions[0].textContent + ".");
      mark(f.text, lang, { ok: true, sentence: null });
      $("page-hint").textContent = "";
    } else start.click();
  }
  function pick(f, q, b) {
    Array.prototype.forEach.call($("questions").children, function (x) { x.setAttribute("aria-pressed", String(x === b)); });
    var ai = $("model").value, lang = $("lang").value;
    if (isLive(ai)) return ask({ text: f.text, question: q.text, lang: lang, truth: q.truth }, ai.slice(5));
    var a = f.answers[ai][q.id];
    show({ text: f.text, question: q.text, answer: a, again: a.again, truth: q.truth, right: a.right, lang: lang,
      note: "Saved answer from " + boot.models[ai] + ", " + boot.tested + ". The check below runs now." });
  }

  // ---------------------------------------------------------------- a live AI (only with run.bat ui)
  var live = [];
  function stopClock() { if (timer) clearInterval(timer); timer = null; }
  function ask(x, ai) {
    var mine = ++turn, began = Date.now(), p = el("p", "box");
    stopClock();
    function tick() { p.textContent = "The AI is reading the document\u2026 " + Math.round((Date.now() - began) / 1000) + " s. A long document can take a few minutes."; }
    tick();
    p.setAttribute("aria-live", "off");
    add(clear($("result")), p);
    timer = setInterval(tick, 1000);
    var body = new URLSearchParams({ token: token, ai: ai, lang: x.lang || "", question: x.question, text: x.text });
    fetch("/api/ask", { method: "POST", body: body }).then(function (r) { return r.json(); }).then(function (r) {
      if (mine !== turn) return;
      stopClock();
      if (r.error) return message(r.error, "stop");
      x.answer = { answer: r.answer, quote: r.quote }; x.again = r.again;
      x.note = "Live answer from " + r.model + ", in " + Math.max(1, Math.round(r.ms / 1000)) + " s.";
      show(x);
    }).catch(function () {
      if (mine !== turn) return;
      stopClock();
      message("Lost contact with the program. Is its window still open?", "stop");
    });
  }

  // ---------------------------------------------------------------- your own document
  function ownInput() {
    var text = $("own-doc").value.trim(), q = $("own-q").value.trim();
    if (!text || !q) { message("Paste a document and type a question first."); return null; }
    return { text: text, question: q };
  }
  function promptFor(x) {
    return boot.prompt.replace("{questions}", function () { return "1. " + x.question; }).replace("{document}", function () { return x.text; });
  }
  /** Reads JSON, or lines such as "Answer: ..." and "Quote: ...". Returns null if there is neither. */
  function readReply(s) {
    var from = s.indexOf("{"), to = s.lastIndexOf("}");
    if (from >= 0 && to > from) {
      try {
        var j = JSON.parse("[" + s.slice(from, to + 1) + "]")[0];
        if (j && j.answer != null) return { answer: String(j.answer), quote: j.quote == null ? "" : String(j.quote) };
      } catch (e) { /* try the plain form */ }
    }
    var a = /(?:^|\n)[\s*"]*answer[\s*"]*[:=]\s*(.+)/i.exec(s), q = /(?:^|\n)[\s*"]*(?:quote|proof)[\s*"]*[:=]\s*(.+)/i.exec(s);
    function tidy(m) { return m ? m[1].replace(/^[\s*"\u201c]+|[\s*"\u201d,]+$/g, "") : ""; }
    return a ? { answer: tidy(a), quote: tidy(q) } : isNotFound(s) ? { answer: "NOT_FOUND", quote: "" } : null;
  }
  $("copy").addEventListener("click", function () {
    var x = ownInput();
    if (!x) return;
    var text = promptFor(x);
    function said(m) { $("copied").textContent = m; }
    function byHand() {
      var t = el("textarea"); t.value = text; document.body.appendChild(t); t.select();
      var ok = false;
      try { ok = document.execCommand("copy"); } catch (e) { /* reported below */ }
      document.body.removeChild(t);
      said(ok ? "Copied. Paste it into any AI chat." : "Your browser blocked copying.");
    }
    clear($("result"));
    if (navigator.clipboard) navigator.clipboard.writeText(text).then(function () { said("Copied. Paste it into any AI chat."); }, byHand);
    else byHand();
  });
  $("own-check").addEventListener("click", function () {
    var x = ownInput();
    if (!x) return;
    var a = readReply($("own-reply").value);
    if (!a) return message("Couldn\u2019t find an answer in that reply. Paste all of it, or write it as two lines: \u201cAnswer: \u2026\u201d and \u201cQuote: \u2026\u201d.");
    x.answer = a;
    show(x);
    $("result").scrollIntoView({ block: "start" });
  });
  $("own-ask").addEventListener("click", function () {
    var x = ownInput();
    if (x) ask(x, $("own-model").value);
  });

  // ---------------------------------------------------------------- start
  function mode(toOwn) {
    own = toOwn; turn++; stopClock();
    $("tab-test").setAttribute("aria-pressed", String(!own));
    $("tab-own").setAttribute("aria-pressed", String(own));
    $("setup-test").hidden = own; $("setup-own").hidden = !own; $("ask").hidden = own;
    document.querySelector(".grid").classList.toggle("one", own);
    clear($("result"));
    if (own) $("page").hidden = true;
    else { $("page").hidden = false; refresh(); }
  }
  $("tab-test").addEventListener("click", function () { if (own) mode(false); });
  $("tab-own").addEventListener("click", function () { if (!own) mode(true); });
  $("doc").addEventListener("change", function () { refresh(); });
  $("lang").addEventListener("change", function () {
    var b = $("questions").querySelector('[aria-pressed="true"]');
    refresh(b && b.getAttribute("data-q"));
  });
  $("model").addEventListener("change", function () {
    var b = $("questions").querySelector('[aria-pressed="true"]');
    turn++; stopClock();
    if (current) questions(current, b && b.getAttribute("data-q"));
  });

  var names = { en: "English", hi: "Hindi", "hi-Latn": "Hinglish", mr: "Marathi", gu: "Gujarati" };
  if (!boot.docs.length) { message("No saved answers yet. Run the tests first."); return; }
  boot.docs.forEach(function (d) { option($("doc"), d.id, d.name); });
  boot.docs[0].langs.forEach(function (l) { option($("lang"), l, names[l] || l); });
  if (boot.start.doc) { $("doc").value = boot.start.doc; $("lang").value = boot.start.lang; }
  var first = boot.start.question;
  if (!token) refresh(first);
  else fetch("/api/ais").then(function (r) { return r.json(); }).catch(function () { return []; }).then(function (list) {
    live = list;
    list.forEach(function (a) { option($("own-model"), a.id, a.name); });
    $("own-live").hidden = !list.length;
    $("own-paste").hidden = !!list.length;
    if (!list.length) $("paste-how").textContent = "No AI is running on this computer. Install Ollama, run \u201collama pull gemma4:e2b\u201d and reload this page to ask one here. Or use any AI chat:";
    refresh(first);
  });
})();
