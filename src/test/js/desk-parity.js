// Checks that the browser desk gives the same verdict as the Java desk on every saved answer.
// Usage: run.bat export-site, then: node src/test/js/desk-parity.js [site] [results/desk.jsonl]
const fs = require("fs");
const path = require("path");
const site = process.argv[2] || "site";
const rows = process.argv[3] || "results/desk.jsonl";
globalThis.window = globalThis;
require(path.resolve(site, "assets/words.js"));
delete globalThis.window;
require(path.resolve(site, "assets/desk.js"));

const latest = new Map();
for (const line of fs.readFileSync(rows, "utf8").split("\n")) {
  if (line.trim()) { const r = JSON.parse(line); latest.set(r.key, r); }
}
let same = 0, different = 0;
for (const r of latest.values()) {
  if (r.injected) continue;                       // those texts are not saved in data/docs
  const desk = new BTL_DESK(fs.readFileSync(`data/docs/${r.docId}/${r.language}.txt`, "utf8"));
  for (const i of r.items) {
    for (const [a, q, want] of [[i.firstAnswer, i.firstQuote, i.firstReason], [i.secondAnswer, i.secondQuote, i.secondReason]]) {
      if (!want) continue;
      const got = desk.check(i.question, a, q).reason;
      if (got === want) same++;
      else { different++; console.log(r.docId, r.language, i.questionId, "java", want, "browser", got); }
    }
  }
}
console.log(`${same} the same, ${different} different`);
process.exit(different ? 1 : 0);
