// Runs the attack list (src/test/resources/attacks.json) through the browser checker. The Java test
// btl.desk.DeskAttacksTest runs the same list, so both must give exactly the reasons written there.
// Usage: run.bat export-site, then: node src/test/js/desk-attacks.js [site] [other desk.js to compare]
const fs = require("fs");
const path = require("path");
const vm = require("vm");
const site = process.argv[2] || "site";
const list = JSON.parse(fs.readFileSync(path.join(__dirname, "../resources/attacks.json"), "utf8"));

function load(deskFile) {
  const box = {};
  box.window = box;
  vm.createContext(box);
  vm.runInContext(fs.readFileSync(path.join(site, "assets/words.js"), "utf8"), box);
  vm.runInContext(fs.readFileSync(deskFile, "utf8"), box);
  return box.BTL_DESK;
}
const stopped = r => !r.startsWith("PASSED");
let wrong = 0;
for (const file of [process.argv[3], path.join(site, "assets/desk.js")].filter(Boolean)) {
  const Desk = load(file), desks = {}, count = {};
  for (const lang in list.documents) desks[lang] = new Desk(list.documents[lang]);
  const checking = file !== process.argv[3];
  for (const c of list.cases) {
    const got = desks[c.lang].check(c.question, c.answer, c.quote).reason;
    const n = count[c.kind] = count[c.kind] || { cases: 0, stopped: 0 };
    n.cases++;
    if (stopped(got)) n.stopped++;
    if (checking && got !== c.reason) {
      wrong++;
      console.log(`  ${c.lang} ${c.kind}: ${c.what}: "${c.answer}" expected ${c.reason}, got ${got}`);
    }
  }
  console.log(file);
  for (const k in count) console.log(`  ${k}: ${count[k].stopped} of ${count[k].cases} stopped`);
}
console.log(wrong ? `${wrong} verdicts are not as written in the list` : "every verdict is as written in the list");
process.exit(wrong ? 1 : 0);
