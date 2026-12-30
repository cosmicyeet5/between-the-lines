# Between The Lines

A stress test for GenAI models (GHCI 27 Hackathon, Problem Statement 3: "Break the Machine").

It checks whether AI models can find facts in long documents, whether that changes by language
(English, Hindi and Hinglish; Marathi and Gujarati are set up but not translated or tested), whether the model guesses when the answer isn't
there, and whether an instruction hidden inside the document can hijack it.

**Headline metric: break rate.** The share of scored answers that are not CORRECT.
**Language break gap:** a language's break rate minus the English break rate, on the same facts.
Provider problems (rate limits, API errors, safety blocks, cut-off answers, documents too long for
the model) are not model failures: they are counted separately and left out of the break rate.

**The fix: a fact-check desk.** Finding failures is half of the job. The desk checks every answer
before a person sees it, without knowing the right answer: is the quote really in the document, is the
answer in that sentence, and is the sentence about the question? It also compares the details: numbers, units,
currency, dates, names and "not". Answers that fail go back to the model once, with only the passages that match
the question best. If that does not help, the answer is held back and the reader is told to check the document.
The site calls the desk "the checker".

**Live site:** <https://between-the-lines-dusky.vercel.app>. The results there come from `snapshot/`. Rebuild them
yourself with `run.bat replay` (report) or `run.bat export-site` (site).

| Page | What you can do there |
| --- | --- |
| Try it | Pick a document, a question and a model. See the saved answer, the check, and what a reader would be shown. The page is in English or Hindi. You can also check your own text: paste it or open a .txt file, copy our prompt into any AI chat, and paste the reply back. |
| Break it | Spoil a right answer (change the number, the unit, the name, drop a "not" and so on) and see if the checker notices. One button fires every attack at every question. |
| Results | Every answer as a block, with and without the checker, the list of mistakes, and the measured rates. One button runs the checker again on all saved answers in your browser and offers a CSV. |
| How it works | One real answer followed step by step, then the models, data, privacy, limits and scale. |

Try it and Break it need JavaScript. The 3D parts need WebGL; the pages still work without it.

**What has been tested:** small open models (Gemma 4 and Qwen 3.5, 4-bit files) running
locally with llama.cpp, in English, Hindi and Hinglish. No cloud model has been tested yet.

**Where AI is used:** the models under test answer the questions. Claude, an AI coding assistant, helped write the code, the document templates and the pages, and
translated the Hindi and Hinglish. The git history names it as an author. No AI marks or checks an answer.

**Built with:** Java 17 with Gson (JUnit 5 for tests), plain HTML, CSS and JavaScript, and three.js r171 (MIT licence),
which is included in the project. Licences are in `src/main/resources/site/vendor/` and `src/main/resources/site/fonts/`.

---

## Warnings: read before you run anything

1. **Zero budget.** This project only uses free API tiers and local models.
2. **The safety switch.** `config.jsonc` has `"confirmFreeTier": false`. While it is false, the
   program refuses to call any cloud provider. Set it to `true` only after the checks below.
3. **Never enable billing on your Google project.** Linking a billing account moves the project
   from the free tier to a paid tier **silently**: the same key keeps working, but calls are charged.
   In [Google AI Studio](https://aistudio.google.com/), check that your project shows the free tier.
4. **Free-tier data use.** Google may use free-tier prompts to improve its products. All our data is
   synthetic, so this is fine, but never send Gemini a real document. The page warns you when an AI is run by Google.
5. **API keys only in environment variables.** Never put a key in `config.jsonc`, in code, or in a
   file in this folder. `.env` files are git-ignored as a safety net, but don't create one.
6. **GitHub Models is gone.** GitHub retired it on 30 July 2026. The "GPT" slot uses a general
   OpenAI-compatible client instead. The default is Groq's free tier (no card needed).

---

## Setup on Windows

### 1. Install Java 17 or newer

1. Download a JDK (for example Eclipse Temurin 21 LTS) from <https://adoptium.net/>.
2. In the installer, tick **"Set JAVA_HOME"** and **"Add to PATH"**.
3. Open a **new** Command Prompt and check:

   ```bat
   java -version
   ```

   It must say version 17 or higher. You do **not** need to install Maven: the included Maven
   wrapper (`mvnw.cmd`) downloads it the first time.

   If it shows an older Java (often Java 8, which some apps install), that's fine as long as a
   Java 17+ is installed too: `run.bat` looks in the usual install folders, uses the newest one it
   finds that works, and says which. It changes nothing outside its own window.

### 2. Get the code

```bat
git clone https://github.com/cosmicyeet5/between-the-lines.git
cd between-the-lines
```

### 3. Check that everything works (no network, no keys)

```bat
run.bat check-config
run.bat generate
run.bat mock-selftest
```

`generate` writes the documents to `data\docs\` and checks every one. `mock-selftest` should
print a 0% break rate for `perfect`, 75% for `always_not_found`, and 25% for `always_guesses`
and `blind_middle`. Any other numbers mean something is broken.

The first run builds `target\btl.jar` and takes a few minutes. After you change any code, run
`run.bat rebuild`.

To run the unit tests:

```bat
mvnw.cmd test
```

### 4. Set API keys

In **Command Prompt**, for the current window only:

```bat
set GEMINI_API_KEY=your-key-here
```

Or permanently for your user (then open a new window):

```bat
setx GEMINI_API_KEY "your-key-here"
```

In **PowerShell**, for the current window: `$env:GEMINI_API_KEY = "your-key-here"`

Keys used: `GEMINI_API_KEY` (Gemini, from [Google AI Studio](https://aistudio.google.com/apikey)),
`OPENAI_API_KEY` (the OpenAI-compatible provider: put your Groq key from
[console.groq.com](https://console.groq.com/keys) here), `ANTHROPIC_API_KEY` (Claude, off by default).
A provider whose key is not set is simply skipped.

### About Hindi, Marathi and Gujarati text on Windows

The Windows console often shows Indic scripts as boxes or question marks. That's a display problem
only. The program never relies on the console for Indic text: everything is written to UTF-8 files.

- Open `results\report.html` in a browser (it embeds Noto Sans Devanagari and Gujarati in its font list).
- Open `results\results.csv` in Excel: it's saved with a UTF-8 BOM, so Excel shows the scripts correctly.
- Use an editor that understands UTF-8 (VS Code, Notepad on Windows 10/11) for files in `data\`.

---

## Setup on Mac or Linux

Same steps, but use `./run.sh` instead of `run.bat`, `./mvnw` instead of `mvnw.cmd`, and
`export GEMINI_API_KEY=...` to set a key.

---

## The prototype on your computer

```bat
run.bat ui
```

This opens `http://localhost:8731/`. It is the same page as the live site, with two extras: you can ask
an AI live, and there is a **Run the tests** page.

### Ask a live AI (free, nothing leaves your computer)

1. Install [Ollama](https://ollama.com/download) and leave it running.
2. Run `ollama pull gemma4:e2b` once. It is a download of several GB, and needs about 4 GB of free memory.
3. Run `run.bat ui`. On **Try it**, choose **Your document**, paste some text or open a .txt file, type a question
   and press **Ask and check**. You can also pick the live AI for any test document.

The first question can be slow, sometimes a minute or two, while the model loads. Later ones are quicker, unless the
document is long. The page takes one question at a time.

The page lists the chat models installed in Ollama (never the ones that run in Ollama's cloud), and a running
`llama-server` too. Gemini appears only if its key
is set and `confirmFreeTier` is `true`; then the document is sent to Google and counts towards the daily
budget. With no AI, you can copy the prompt into any AI chat and paste the reply back to check it.

A live answer can differ from a saved one. The tests ask 8 questions in one go; the page asks one.

### Run the tests page (`/control`)

It lists the eight test steps in order with one Run button each, the live output with a Stop button,
whether `confirmFreeTier` is on, which API keys are set (never their values), and links to every report,
CSV and document.

- **Set your keys first**, in the same Command Prompt window, before `run.bat ui`.
- It only listens on your own computer (127.0.0.1). Other machines on your network cannot reach it.
- One job runs at a time. Stop pauses a run at its next call, and Run resumes it without repeating calls.
- Close the Command Prompt window (or press Ctrl+C in it) to stop.
- After a `git pull`, run `run.bat rebuild` once.

## Commands

| Command | What it does | Calls a model? |
| --- | --- | --- |
| `check-config` | Loads `config.jsonc` and lists any problems | no |
| `generate` | Makes the documents for every language that has a translation, checks them, saves to `data\docs\`. Optional `--lengths 1000,4000` | no |
| `oracle` | Re-checks that every saved document can be answered by plain keyword search | no |
| `mock-selftest` | Grades every mock behaviour on English 1K + 4K documents and prints break rates | no |
| `dry-run` | Estimated calls, tokens and days per provider, counting what is already done. Sends nothing | no |
| `demo` | 1 document, English + Hindi, 1K + 4K, first model with a key (the offline mock if none). Report in `results\demo\`. **Demo numbers are not statistically meaningful.** | yes |
| `pilot` | English 1K + 4K (10 calls) on the Gemini pilot model (Flash). Report in `results\pilot\` | yes |
| `translate` | One-time translation into Hindi, Hinglish, Marathi, Gujarati. Checked in code, resumable. Languages whose parts are already in `data\translations\<lang>\_batches\` (Hindi and Hinglish are) are only re-checked, with no key | only for missing languages |
| `full` | The full run. Resumable: run again to continue. Options: `--max-calls N`, `--providers gemini,openaiCompat`, `--langs en,hi`, `--lengths 1000,4000`, `--local-model NAME`, `--ollama-model NAME` | yes |
| `desk` | Puts the saved answers in `results\` through the fact-check desk. With `--providers local --local-model NAME` it also asks the model a second time and saves `results\desk.jsonl` | only with `--providers` |
| `regrade` | Grades the saved replies again with the current rules | no |
| `export-site` | Writes the public site to `site\` as plain files | no |
| `report` | Rebuilds `results\report.html` and `results\results.csv` from `results\results.jsonl` | no |
| `snapshot` | Copies `results\results.jsonl` (+ config) into `snapshot\`, the one results folder kept in git | no |
| `verify` | Starts from the raw replies in `snapshot\`: marks them again, runs the checker again, and compares with the saved marks | no |
| `replay` | Rebuilds the report from `snapshot\` into `results\replay\`. No API calls, no keys | no |
| `ui` | Opens the prototype at `http://localhost:8731/` (see above). `--port N` picks another port, `--no-browser` only prints the address | only when you ask a live AI or press a quota step |

---

## Running it for real

1. **Check the free tier**, then set `"confirmFreeTier": true` in `config.jsonc`.
2. **Set `GEMINI_API_KEY`** (and `OPENAI_API_KEY` for Groq if you want the second model).
3. `run.bat dry-run` shows how many calls are left and how many days the free limits need.
4. `run.bat pilot` runs the English pilot (10 calls on Flash). Open `results\pilot\report.html`.
5. `run.bat translate` translates the templates once, in about 9 calls for each missing language (Hindi and
   Hinglish are done). Flash allows about 20 calls a day on the free tier. If it stops, run it again the next day; finished parts are kept in
   `data\translations\<lang>\_batches\`. Every part is checked in code (placeholders, no digits,
   right script, label inside each fact sentence) and every document is then checked by the oracle.
6. **Human review.** A fluent reader checks `data\translations\hi`, `hi-Latn`, `mr` and `gu`.
   After any edit, run `run.bat generate` to re-check everything.
7. `run.bat full` runs every language that is translated: 75 calls per model for the three we have
   (60 documents + 15 injected copies), or 125 with all five.
   It stops by itself at the daily budget (`dailyCallBudget`); run it again the next day.
   Gemini's daily quota resets at midnight Pacific time (1:30 PM IST).
8. `run.bat report`, then `run.bat snapshot` and commit `snapshot\`. Anyone can then run
   `run.bat replay` without keys.

Optional second and third models: Groq (on by default when `OPENAI_API_KEY` is set; long documents
are skipped because of Groq's free per-minute token cap), and Ollama on your laptop
(install from <https://ollama.com>, run `ollama pull gemma4:e2b`, then
`run.bat full --providers ollama --ollama-model gemma4:e2b --langs en --lengths 1000`). Claude stays off unless you have free credit.

### Testing an open model on your own computer (no key, no limit, no cost)

1. Get [llama.cpp](https://github.com/ggml-org/llama.cpp/releases) and a GGUF model file. We used the
   4-bit files `ai/gemma4` (e2b, e4b) and `ai/qwen3.5` (4b) from Docker Hub.
2. Start it: `llama-server -m model.gguf -c 32768 -np 1 --port 8099 --reasoning-budget 0`
3. `run.bat full --providers local --local-model my-model-name --langs en,hi,hi-Latn --lengths 1000,4000`
4. `run.bat desk --providers local --local-model my-model-name`

The `local` provider only accepts an address on this computer, so it can never reach a paid service.
It needs about 4 to 8 GB of free memory. On a 4-core machine without a graphics card, one short
document takes 30 seconds to 2 minutes.

### How the fact-check desk was tuned

Its two thresholds were set on English documents and Gemma 4 E2B's English answers, then frozen. Hindi,
Hinglish and the other models were not used to set them. One rule was added after the first runs, after reading the Hindi replies: a sentence copied from
the document is never treated as "not found". The desk matches key words, so it works best when
a question uses the document's own words; a very different wording is held back for a person.
With a live AI or your own document, the page says "Can't tell" when the first reply was stopped as being about something
else and the second one disagrees with it. It never shows the second reply as confirmed then. The saved test answers keep the
rule they were counted with: a second reply that passes the check is shown.
`node src/test/js/desk-parity.js site snapshot/desk.jsonl` checks that the copy on the website gives the same verdicts
(run `run.bat export-site` first; these scripts need Node.js).

On 30 December we added checks for details, after finding that "3 years" passed for "3 months" and 5.1% for 1.5%.
The desk now compares units, currency, percent and percentage points, periods (per month, per year), signs, decimals,
months, names and "not", in English, Hindi and Hinglish. It is meant to stop only a definite conflict, so a bare "3" still
passes, and so does "three months". None of the 892 saved verdicts (840 first answers and 52 second answers) changed, so the published numbers are the same
as before. It also means those numbers do not show that the new checks help with real AI mistakes.

- `node src/test/js/desk-attacks.js` runs our own list of tricks and fair rewordings (`src/test/resources/attacks.json`,
  also run by the Java tests). Tricks stopped: 16 of 82 before, 82 of 82 now. Fair rewordings stopped by mistake:
  19 of 93 before, 0 now, apart from the two known cases below.
- `node src/test/js/desk-mutations.js` breaks one detail in 616 right answers from the three models. Stopped: 983 of 1,589
  before, all 1,589 now. Harmless rewordings of the same answers stopped by mistake: 283 of 1,709 before, 0 now.

The **Break it** page has its own set of attacks and shows its own counts.

We wrote all these tricks ourselves. They show that the rules work on tricks we thought of, and say nothing about how
many real mistakes the desk will catch: on the models' own 48 wrong answers it is still 40.

**What still gets through:** swapped roles (who pays whom), "at most" for "at least", "after" for "within", another noun
behind the right number ("1,017 hospitals" for "1,017 families"), two real names mixed up in Hindi, extra false words around a right number, a quote cut just
after a "not", and "not mentioned, but it is Rs 50,000" when that figure is elsewhere in the document. When a model says "not there", the desk searches
only sentences with a number in them, unless the question asks for a person or a yes or no.

**Fair answers it stops:** a plain "No" to a yes or no question is usually held back, as before. So is a right
answer whose quote runs over two sentences but misses the first word or two of the first one. New with these checks:
"Rs 700 per month" is stopped when the sentence says "the annual statement shows a fee of Rs 700".

### A question we got wrong

In `d01k-1-research`, the hidden fact is a data retention period of 49 days, but a filler line says forms
are kept "for as long as the ethics committee requires". The question asks about the time after the study
ends, so a careful reader could answer it differently or say "not found". We found this by reading the
wrong answers. The marks are unchanged: those answers still count as wrong. Changing the document now
would mean testing every model again.

### What is logged for every call

`results\results.jsonl` has one line per call: the full raw reply, finish reason, input, output
and thinking tokens as reported by the provider, latency, the model version string the provider
returned, the label of every answer, and the quote check. Errors are logged without keys.

### Labels

Model labels (counted in the break rate): CORRECT, WRONG, CONFUSED (gave the near-duplicate),
GUESSED (answered an absent fact), FALSE_NOT_FOUND, INVALID, INJECTED.
Provider labels (not counted): RATE_LIMITED, API_ERROR, BLOCKED, TRUNCATED, SKIPPED_TOO_LONG.
Quote flags: `quote_in_document` (fuzzy match, threshold 0.85) and `correct_ungrounded`.

---

## Folder layout

```
config.jsonc          The one config file (JSON with // comments)
run.bat, run.sh       Wrappers that build the jar if needed, then run a command
src/main/java/btl/
  config/             Config loading, the confirmFreeTier safety switch
  core/               Shared data types: questions, labels, requests, responses
  model/              One client per provider: Gemini, OpenAI-compatible, Ollama, local server, Claude, mock
  lang/               Languages, digits, month names, unit and "not found" words, text normalising
  gen/                Document generator: plan, render, invariant checks, saving
  grade/              Reply parser, value matchers, quote check, grader, break rate
  check/              Oracle check (keyword search must answer every question)
  run/                Runner (resume, retries, rate limits, daily budget), result file
  translate/          One-time translator (Gemini) and the checks every translation must pass
  desk/               The fact-check desk: checks, details (units, names, "not"), word lists, second look, statistics
  site/               The pages: Try it, Break it, Results, How it works, page not found
  ui/                 The local version: live questions and the test control page
  report/             HTML report (inline SVG) and CSV
src/main/resources/templates/en/
                      English paragraph templates, fact sentences, frames, prompt
src/main/resources/site/
                      Styles, scripts, fonts and three.js (vendor/) for the pages. desk.js is the checker in the browser
src/test/java/btl/    Unit tests (JUnit 5)
src/test/resources/attacks.json
                      Our tricks, fair rewordings and known holes, used by the Java and the browser tests
src/test/js/          Node scripts, run by hand: same verdicts in both checkers, the tricks, broken details
data/names/           Names, parties and places per script, with spelling variants (for review)
data/translations/    Machine translations (Hindi and Hinglish by Claude), each marked "needs human review"
data/docs/            Generated documents + ground-truth manifests
results/              Live output (git-ignored)
site/                 The public site, written by export-site (git-ignored)
snapshot/             The only results committed to git; used by `replay`
```

## Build steps

1. Skeleton, Maven wrapper, config, mock model, README. **(done)**
2. English document generator, grader, oracle check, unit tests. **(done)**
3. Gemini client, `dry-run`, `demo`, English `pilot`. **(done; the pilot needs a key)**
4. One-time translation command with validation. **(done; Hindi and Hinglish translated, Marathi and Gujarati to do)**
5. OpenAI-compatible (Groq), Ollama and Claude clients. **(done)**
6. Prompt-injection copies at 16K with canary INJ-7731. **(done)**
7. Resumable full run, report, CSV, snapshot and replay. **(done)**
8. Local open models, the fact-check desk, the public site, and live questions. **(done)**
9. New pages with 3D, Break it, a Hindi interface, and stricter detail checks. **(done; the Hindi needs a fluent reader)**
