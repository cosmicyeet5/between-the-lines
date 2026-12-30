// Runs the real checker (desk.js) over every saved answer, away from the page so it stays responsive.
// In: {answers}. Out: {at, of} while working, then {done, counts, rows}, or {error}.
self.window = self;                       // words.js writes to window
importScripts("/assets/words.js", "/assets/desk.js");

function passed(v) { return v.reason === "PASSED" || v.reason === "PASSED_NOT_FOUND"; }

self.onmessage = async function (e) {
  try {
    const groups = new Map();
    e.data.answers.forEach(function (a) {
      const k = a.doc + "-" + a.lang;
      if (!groups.has(k)) groups.set(k, []);
      groups.get(k).push(a);
    });
    const counts = { answers: 0, wrong: 0, caught: 0, falseAlarms: 0, shown: 0, shownWrong: 0, held: 0 };
    const rows = [];
    let at = 0;
    for (const [name, answers] of groups) {
      const reply = await fetch("/data/" + name + ".json");
      if (!reply.ok) throw new Error("Could not load " + name);
      const file = await reply.json();
      const desk = new self.BTL_DESK(file.text);
      const questions = new Map(file.questions.map(function (q) { return [q.id, q]; }));
      for (const a of answers) {
        const q = questions.get(a.q), saved = file.answers[a.model][a.q];
        const first = desk.check(q.text, saved.answer, saved.quote);
        const second = !passed(first) && saved.again ? desk.check(q.text, saved.again.answer, saved.again.quote) : null;
        const shown = passed(first) ? saved : second && passed(second) ? saved.again : null;
        counts.answers++;
        if (!saved.right) counts.wrong++;
        if (!passed(first)) counts[saved.right ? "falseAlarms" : "caught"]++;
        if (!shown) counts.held++;
        else { counts.shown++; if (!shown.right) counts.shownWrong++; }
        // Compare with the verdicts we published for this very answer, not only the totals.
        const same = first.reason === a.first && (second ? second.reason : "") === (passed(first) ? "" : a.second || "");
        rows.push([a.doc, a.lang, a.model, a.pages, a.q, a.kind, q.text, q.truth || "Not in the document", saved.answer, saved.quote,
          saved.right ? "right" : "wrong", a.first, first.reason, second ? saved.again.answer : "", second ? saved.again.quote : "",
          second ? (saved.again.right ? "right" : "wrong") : "", a.second || "", second ? second.reason : "",
          shown ? "shown" : "held back", same ? "same" : "different"]);
      }
      self.postMessage({ at: ++at, of: groups.size });
    }
    self.postMessage({ done: true, counts: counts, rows: rows });
  } catch (err) {
    self.postMessage({ error: String(err && err.message || err) });
  }
};
