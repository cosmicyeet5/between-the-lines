// How it works: the five steps on the 3D desk, the contents list, the checker's stopwatch, and copy buttons.
// The page reads the same without any of this.
(function () {
  "use strict";
  var $ = function (id) { return document.getElementById(id); };
  var calm = window.matchMedia("(prefers-reduced-motion: reduce)");

  // ---------------------------------------------------------------- the five steps
  var data = $("walk"), steps = Array.prototype.slice.call(document.querySelectorAll(".st")), stage = $("stage");
  var desk = null, current = -1, locked = 0;

  function show(i) {
    if (i === current) return;
    if (current >= 0) steps[current].removeAttribute("aria-current");
    current = i;
    if (i >= 0) steps[i].setAttribute("aria-current", "step");
    $("where").textContent = i < 0 ? "The whole desk" : "Step " + (i + 1) + " of " + steps.length;
    // Not "disabled": that would drop the keyboard focus, and the arrow keys with it.
    $("prev").setAttribute("aria-disabled", String(i < 0));
    $("next").setAttribute("aria-disabled", String(i === steps.length - 1));
    $("next").textContent = i < 0 ? "First step" : "Next step";
    if (desk) desk.go(i);
  }
  /** Moves to a step on request. The scroll that follows must not change the step on its way. */
  function goTo(i, quick) {
    i = Math.max(-1, Math.min(steps.length - 1, i));
    show(i);
    locked = Date.now() + 1200;
    var smooth = !quick && !calm.matches;
    if (i < 0) window.scrollTo({ top: 0, behavior: smooth ? "smooth" : "auto" });
    else steps[i].scrollIntoView({ block: wide() ? "center" : "start", behavior: smooth ? "smooth" : "auto" });
    if (!smooth) locked = Date.now() + 120;
  }
  function wide() { return window.innerWidth > 980; }
  /** The step on the reading line: just above the middle, or just under the desk on a phone. */
  function read() {
    if (Date.now() < locked) return;
    // Before any scrolling, or while the desk on a phone has not reached the top yet: the whole desk.
    if (wide() ? window.scrollY < 24 : stage.getBoundingClientRect().top > 60) { show(-1); return; }
    var line = wide() ? window.innerHeight * 0.5 : stage.getBoundingClientRect().bottom + 150, at = -1;
    for (var i = 0; i < steps.length; i++) if (steps[i].getBoundingClientRect().top <= line) at = i;
    show(at);
  }

  function startWalk() {
    if (!data || !stage) return;
    // The papers are painted with the page's own font, so wait for it, but not for long.
    var font = Promise.race([Promise.all([400, 600, 800].map(function (w) { return document.fonts.load(w + " 16px Franklin"); })),
      new Promise(function (done) { setTimeout(done, 2000); })]).catch(function () {});
    Promise.all([import("/assets/how3d.js"), font]).then(function (got) {
      var m = got[0];
      document.body.classList.add("has3d");
      stage.hidden = false;
      try {
        desk = m.createWalk($("desk3d"), JSON.parse(data.textContent), {
          calm: function () { return calm.matches; },
          onPick: function (i) { goTo(i); },
          onLost: plain
        });
      } catch (e) { plain(); return; }
      window.BTL_WALK = desk;
      $("prev").addEventListener("click", function () { goTo(current - 1); });
      $("next").addEventListener("click", function () { goTo(current + 1); });
      $("stepper").addEventListener("keydown", function (e) {
        var to = { ArrowRight: current + 1, ArrowDown: current + 1, ArrowLeft: current - 1, ArrowUp: current - 1, Home: -1, End: steps.length - 1 }[e.key];
        if (to === undefined) return;
        e.preventDefault();
        goTo(to, true);
      });
      window.addEventListener("scroll", read, { passive: true });
      window.addEventListener("resize", read, { passive: true });
      document.addEventListener("scrollend", function () { locked = 0; read(); });
      current = -2; show(-1); read();
    }, function () { /* no 3D: the list is the page */ });
  }
  function plain() {
    desk = null;
    stage.hidden = true;
    document.body.classList.remove("has3d");
    if (current >= 0) steps[current].removeAttribute("aria-current");
  }

  // ---------------------------------------------------------------- where am I
  function contents() {
    var links = Array.prototype.slice.call(document.querySelectorAll(".toc a"));
    var parts = links.map(function (a) { return document.querySelector(a.getAttribute("href")); });
    if (!("IntersectionObserver" in window)) return;
    var seen = new Set();
    var watch = new IntersectionObserver(function (list) {
      list.forEach(function (e) { if (e.isIntersecting) seen.add(e.target); else seen.delete(e.target); });
      var first = parts.findIndex(function (p) { return seen.has(p); });
      links.forEach(function (a, i) { if (i === first) a.setAttribute("aria-current", "true"); else a.removeAttribute("aria-current"); });
    }, { rootMargin: "-12% 0px -62% 0px" });
    parts.forEach(function (p) { if (p) watch.observe(p); });
  }

  // ---------------------------------------------------------------- timing the checker here and now
  var table = $("times"), again = $("time");

  /** Every saved answer to one document, checked over and over for about a tenth of a second. */
  function timeOne(doc) {
    var list = [];
    Object.keys(doc.answers).forEach(function (m) {
      doc.questions.forEach(function (q) {
        var a = doc.answers[m][q.id];
        if (a) list.push([q.text, a.answer, a.quote]);
      });
    });
    var per = doc.questions.length, rounds = 0, checks = 0, t0 = performance.now(), took = 0;
    do {
      for (var from = 0; from + per <= list.length; from += per) {
        var desk = new window.BTL_DESK(doc.text);         // reading the document counts too
        for (var i = from; i < from + per; i++) { desk.check(list[i][0], list[i][1], list[i][2]); checks++; }
        rounds++;
      }
      took = performance.now() - t0;
    } while (took < 120);
    return { ms: took / rounds, checks: checks };
  }
  var started = false;
  function stopwatch() {
    started = true;
    var rows = Array.prototype.slice.call(table.querySelectorAll("tr[data-doc]")), total = 0;
    again.disabled = true;
    again.textContent = "Timing";
    var chain = Promise.resolve();
    rows.forEach(function (row) {
      chain = chain.then(function () {
        return fetch("/data/" + row.dataset.doc + ".json").then(function (r) { if (!r.ok) throw new Error(); return r.json(); });
      }).then(function (doc) {
        return new Promise(function (done) { setTimeout(function () { done(timeOne(doc)); }, 30); });
      }).then(function (t) {
        total += t.checks;
        row.querySelector(".live").textContent = (t.ms < 1 ? "under 0.001" : (t.ms / 1000).toFixed(3)) + " seconds";
      });
    });
    chain.then(function () {
      $("timed").textContent = "Checker: just timed in this browser, on your device. The average of " + total.toLocaleString("en-IN")
        + " checks of real saved answers, including reading the document.";
      again.textContent = "Time it again";
    }, function () {
      $("timed").textContent = "Checker: the timing did not run. Reload the page to try again.";
      again.textContent = "Try again";
    }).then(function () { again.disabled = false; again.hidden = false; });
  }
  function startTiming() {
    if (!table || !window.BTL_DESK) return;
    again.addEventListener("click", stopwatch);
    if (!("IntersectionObserver" in window)) { again.hidden = false; return; }
    var once = new IntersectionObserver(function (list) {
      if (list.some(function (e) { return e.isIntersecting; })) { once.disconnect(); if (!started) stopwatch(); }
    }, { rootMargin: "200px" });
    once.observe(table);
    setTimeout(function () { if (!started) stopwatch(); }, 6000);      // so a printed copy has the figures too
  }

  // ---------------------------------------------------------------- copy buttons
  function copyButtons() {
    if (!navigator.clipboard) return;
    document.querySelectorAll(".body pre").forEach(function (pre) {
      var box = document.createElement("div"), b = document.createElement("button"), said = document.createElement("span"), t;
      box.className = "cmd";
      pre.parentNode.insertBefore(box, pre);
      b.type = "button";
      b.textContent = "Copy";
      b.setAttribute("aria-label", "Copy the command");
      said.className = "skip";
      said.setAttribute("role", "status");
      box.append(pre, b, said);
      b.addEventListener("click", function () {
        navigator.clipboard.writeText(pre.textContent.trim()).then(function () { say("Copied"); }, function () { say("Select it"); });
      });
      function say(word) {
        b.textContent = word;
        said.textContent = word;
        clearTimeout(t);
        t = setTimeout(function () { b.textContent = "Copy"; said.textContent = ""; }, 1800);
      }
    });
  }

  contents();
  copyButtons();
  startWalk();
  if (document.readyState === "complete") startTiming(); else window.addEventListener("load", startTiming);   // desk.js loads after this file
})();
