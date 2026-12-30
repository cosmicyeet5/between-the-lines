// The results page: the field of answers (results3d.js), the list of mistakes, and "run the checker again".
(function () {
  "use strict";
  var $ = function (id) { return document.getElementById(id); };
  var stage = $("stage");
  if (!stage) return;
  var still = window.matchMedia("(prefers-reduced-motion: reduce)");
  var data = fetch("/data/answers.json").then(function (r) {
    if (!r.ok) throw new Error("answers.json: " + r.status);
    return r.json();
  });

  function el(tag, cls, text) {
    var e = document.createElement(tag);
    if (cls) e.className = cls;
    if (text != null) e.textContent = text;
    return e;
  }
  function link(a) {
    return "/index.html?" + new URLSearchParams({ doc: a.doc, lang: a.lang, model: a.model, q: a.q }).toString();
  }
  function said(x) { return /^\W*not[_ ]found\W*$/i.test(x || "") ? "It\u2019s not in the document" : x && x.trim() ? x : "(no answer)"; }

  function what(d, a) { return d.words[a.path + (a.unusable ? "Unusable" : "")]; }

  // ---------------------------------------------------------------- the switch and its key (works without the blocks)
  var field = null;
  function mode() { return document.querySelector("input[name=mode]:checked").value; }
  function showKey() {
    $("key-without").classList.toggle("off", mode() !== "without");
    $("key-with").classList.toggle("off", mode() !== "with");
  }
  $("mode").addEventListener("change", function () { showKey(); if (field) field.setMode(mode()); });
  showKey();

  // ---------------------------------------------------------------- the blocks
  var NAMES = { FOUND: "The answer is there", LOOKALIKE: "There, with a look-alike", ABSENT: "Not in the document" };
  function groupsFor(by, d) {
    var map = new Map();
    d.answers.forEach(function (a, i) {
      var key = by === "model" ? a.model + "|" + a.lang : by === "pages" ? a.pages : a.kind;
      if (!map.has(key)) {
        map.set(key, by === "model" ? { name: d.models[a.model], sub: d.langs[a.lang], row: a.model, items: [] }
          : { name: by === "pages" ? a.pages : NAMES[a.kind] || a.kind, sub: "", row: "", items: [] });
      }
      map.get(key).items.push(i);
    });
    var out = Array.from(map.entries());
    if (by === "model") {
      var m = Object.keys(d.models), l = Object.keys(d.langs);
      out.sort(function (x, y) {
        var a = x[0].split("|"), b = y[0].split("|");
        return m.indexOf(a[0]) - m.indexOf(b[0]) || l.indexOf(a[1]) - l.indexOf(b[1]);
      });
    } else if (by === "pages") out.sort(function (x, y) { return parseInt(x[0], 10) - parseInt(y[0], 10); });
    else out.sort(function (x, y) { return Object.keys(NAMES).indexOf(x[0]) - Object.keys(NAMES).indexOf(y[0]); });
    var all = Object.keys(d.models).length;
    return out.map(function (e) {
      // A length that only one AI was tested on is not comparable with the others, so say so on the desk.
      var used = new Set(e[1].items.map(function (i) { return d.answers[i].model; }));
      if (by === "pages" && all > 1 && used.size === 1) e[1].sub = "Only " + d.models[Array.from(used)[0]];
      return e[1];
    });
  }

  function card(d, a) {
    var q = d.questions[a.doc + "-" + a.lang + "/" + a.q], box = el("div", "answer-card"), dl = el("dl");
    var p = el("p", "q", q.text);
    p.lang = a.lang;
    box.appendChild(p);
    if (q.english) box.appendChild(el("p", "en", q.english));
    [["AI said", said(a.said), a.said], ["Right answer", q.truth || "Not in the document", q.truth]].forEach(function (x) {
      dl.appendChild(el("dt", "", x[0]));
      var dd = el("dd", "", x[1]);
      if (x[2] && x[1] === x[2]) dd.lang = a.lang;
      dl.appendChild(dd);
    });
    box.appendChild(dl);
    box.appendChild(el("p", "did", what(d, a)));
    box.appendChild(el("p", "from", d.models[a.model] + ", " + d.langs[a.lang] + ", " + d.docs[a.doc] + ", " + a.pages));
    var go = el("a", "", "Open this answer");
    go.href = link(a);
    box.appendChild(go);
    return box;
  }

  // The browser may put the switch, the grouping and the filters back after "Back", so read them all again.
  var grouped = null, regroup = function () {};
  window.addEventListener("pageshow", function () {
    showKey();
    filter();
    if (field) { field.setMode(mode()); regroup(); }
  });

  data.then(function (d) {
    return import("/assets/results3d.js").then(function (m) {
      field = m.createField(stage, {
        answers: d.answers, groups: groupsFor($("group").value, d), mode: mode(), reducedMotion: still.matches,
        card: function (i) { return card(d, d.answers[i]); }, link: function (i) { return link(d.answers[i]); },
        onStep: function (at, of, i) {
          $("step-at").textContent = at + " of " + of;
          var a = d.answers[i], q = d.questions[a.doc + "-" + a.lang + "/" + a.q];
          $("step-say").textContent = at + " of " + of + ". " + (q.english || q.text) + " The AI said: " + said(a.said).replace(/[.\s]+$/, "") + ". " + what(d, a);
        },
        onClose: function () { $("next").focus({ preventScroll: true }); },
        onLost: function () { $("stage-bar").hidden = true; $("stage-note").hidden = false; }
      });
      window.BTL_FIELD = field;                      // for tests: finish() jumps to the end and draws one frame
      $("stage-note").hidden = true;
      $("stage-bar").hidden = false;
      grouped = $("group").value;
      regroup = function () {
        if (grouped === $("group").value) return;
        grouped = $("group").value;
        field.setGroups(groupsFor(grouped, d));
      };
      $("group").addEventListener("change", regroup);
      $("prev").addEventListener("click", function () { field.step(-1); });
      $("next").addEventListener("click", function () { field.step(1); });
      still.addEventListener("change", function () { field.setReducedMotion(still.matches); });
    });
  }).catch(function () { $("stage-note").hidden = false; });

  // ---------------------------------------------------------------- the list
  var rows = Array.from(document.querySelectorAll(".flags tbody tr"));
  function filter() {
    var paths = $("f-path").value.split(" "), m = $("f-model").value, l = $("f-lang").value, n = 0;
    rows.forEach(function (r) {
      var ok = (!paths[0] || paths.indexOf(r.dataset.path) >= 0) && (!m || r.dataset.model === m) && (!l || r.dataset.lang === l);
      r.hidden = !ok;
      if (ok) n++;
    });
    $("f-count").textContent = n ? n + " of " + rows.length + " answers" : "No answers match. Try a wider filter.";
    document.querySelector(".flag-scroll").scrollTop = 0;
  }
  ["f-path", "f-model", "f-lang"].forEach(function (id) { $(id).addEventListener("change", filter); });
  $("filters").hidden = false;
  filter();

  // ---------------------------------------------------------------- run the checker again
  var go = $("rerun-go"), csvUrl = null, worker = null;
  var say = function (text, cls) { var p = $("rerun-say"); p.textContent = text; p.className = cls || ""; };
  data.then(function () { go.disabled = false; }, function () { say("The saved answers could not be loaded. Reload the page to try again.", "bad"); });
  function fail(why) {
    if (worker) worker.terminate();
    worker = null;
    go.disabled = false;
    $("rerun-progress").hidden = true;
    say("The check stopped early: " + why + ". Press the button to try again.", "bad");
  }
  go.addEventListener("click", function () {
    data.then(function (d) {
      if (worker) return;
      var start = performance.now(), bar = $("rerun-bar");
      go.disabled = true;
      say("");
      $("rerun-csv").hidden = true;
      $("rerun-progress").hidden = false;
      bar.value = 0;
      $("rerun-at").textContent = "Loading documents";
      document.querySelectorAll(".compare tbody tr").forEach(function (r) {
        r.className = "";
        r.querySelector(".now").textContent = r.querySelector(".same").textContent = "\u2013";
      });
      worker = new Worker("/assets/results-worker.js");
      worker.onerror = function (e) { fail(e.message || "the checker could not start"); };
      worker.onmessage = function (e) {
        var m = e.data;
        if (m.error) return fail(m.error);
        if (!m.done) {
          bar.max = m.of;
          bar.value = m.at;
          $("rerun-at").textContent = m.at + " of " + m.of + " documents";
          return;
        }
        worker.terminate();
        worker = null;
        finish(d, m, (performance.now() - start) / 1000);
      };
      worker.postMessage({ answers: d.answers });
    });
  });

  function finish(d, m, seconds) {
    var allSame = true, different = 0, reworded = 0;
    document.querySelectorAll(".compare tbody tr").forEach(function (r) {
      var k = r.dataset.key, same = m.counts[k] === d.published[k];
      if (!same) allSame = false;
      r.className = same ? "yes" : "no";
      r.querySelector(".now").textContent = m.counts[k].toLocaleString("en");
      r.querySelector(".same").textContent = same ? "Match" : "Different";
    });
    m.rows.forEach(function (r) {
      var end = r.length - 1;
      if (r[end - 1] !== "same") different++;
      else if (r[end] !== "same") reworded++;
    });
    $("rerun-progress").hidden = true;
    go.disabled = false;
    var time = seconds.toFixed(1) + " seconds";
    if (allSame && !different) say("Checked in " + time + ". Every count matches, and so does the verdict on each of the " + m.rows.length + " answers." + (reworded
      ? " For " + reworded + ", the reason given has changed." : ""), "good");
    else say("Checked in " + time + ". " + different + (different === 1 ? " verdict differs" : " verdicts differ") + " from the published ones. The CSV shows which.", "bad");
    var head = ["document", "language", "ai", "length", "question_number", "kind", "question", "right_answer", "ai_answer", "ai_quote", "saved_mark",
      "published_verdict", "your_verdict", "second_answer", "second_quote", "second_mark", "published_second_verdict", "your_second_verdict", "outcome", "verdict_compared", "reason_compared"];
    var csv = "\uFEFF" + [head].concat(m.rows).map(function (r) {     // the mark at the start lets Excel read Hindi
      return r.map(function (c) { return "\"" + String(c == null ? "" : c).replace(/"/g, "\"\"") + "\""; }).join(",");
    }).join("\r\n") + "\r\n";
    if (csvUrl) URL.revokeObjectURL(csvUrl);
    csvUrl = URL.createObjectURL(new Blob([csv], { type: "text/csv;charset=utf-8" }));
    $("rerun-csv").href = csvUrl;
    $("rerun-csv").hidden = false;
  }
})();
