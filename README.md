# Between The Lines

A stress test for GenAI models (GHCI 27 Hackathon, Problem Statement 3: "Break the Machine").

It checks whether AI models can find facts in long documents, whether that changes by language
(English, Hindi, Hinglish, Marathi, Gujarati), whether the model guesses when the answer isn't
there, and whether an instruction hidden inside the document can hijack it.

**Headline metric: break rate.** The share of scored answers that are not CORRECT.
**Language break gap:** a language's break rate minus the English break rate, on the same facts.
Provider problems (rate limits, API errors, safety blocks, cut-off answers, documents too long for
the model) are not model failures: they are counted separately and left out of the break rate.

> **Build status:** step 2 of 7 (English generator, grader, oracle check). Real model calls arrive in step 3.

---

## Warnings: read before you run anything

1. **Zero budget.** This project only uses free API tiers and local models.
2. **The safety switch.** `config.jsonc` has `"confirmFreeTier": false`. While it is false, the
   program refuses to call any cloud provider. Set it to `true` only after the checks below.
3. **Never enable billing on your Google project.** Linking a billing account moves the project
   from the free tier to a paid tier **silently**: the same key keeps working, but calls are charged.
   In [Google AI Studio](https://aistudio.google.com/), check that your project shows the free tier.
4. **Free-tier data use.** Google may use free-tier prompts to improve its products. All our data is
   synthetic, so this is fine, but never paste real documents into this tool.
5. **API keys only in environment variables.** Never put a key in `config.jsonc`, in code, or in a
   file in this folder. `.env` files are git-ignored as a safety net, but don't create one.
6. **GitHub Models is gone.** GitHub retired it on 30 July 2026. The "GPT" slot uses a general
   OpenAI-compatible client instead; the free provider is chosen in build step 5.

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

### 2. Get the code

```bat
git clone https://github.com/<your-username>/between-the-lines.git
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

### 4. Set API keys (only when you reach build step 3)

In **Command Prompt**, for the current window only:

```bat
set GEMINI_API_KEY=your-key-here
```

Or permanently for your user (then open a new window):

```bat
setx GEMINI_API_KEY "your-key-here"
```

In **PowerShell**, for the current window: `$env:GEMINI_API_KEY = "your-key-here"`

Keys used: `GEMINI_API_KEY` (Gemini), `OPENAI_API_KEY` (the OpenAI-compatible provider),
`ANTHROPIC_API_KEY` (Claude, off by default).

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

## Commands

| Command | What it does | Available from |
| --- | --- | --- |
| `check-config` | Loads `config.jsonc` and lists any problems | step 1 |
| `generate` | Makes the documents for every language that has a translation, checks them, saves to `data\docs\`. Optional `--lengths 1000,4000` | step 2 |
| `oracle` | Re-checks that every saved document can be answered by plain keyword search | step 2 |
| `mock-selftest` | Grades every mock behaviour on English 1K + 4K documents and prints break rates; raw replies in `results\selftest\` | step 1 (graded from step 2) |
| `demo` | 1 document, English + Hindi, 1K + 4K, first enabled model, under 10 minutes. **Demo numbers are not statistically meaningful.** | step 3 |
| `dry-run` | Prints estimated calls and tokens per provider per day. Sends nothing | step 3 |
| `full` | The full run. Resumable: rerun to continue. `--max-calls N` to split across days | step 7 |
| `report` | Builds `results\report.html` and `results\results.csv` | step 7 |
| `replay` | Rebuilds the report from the committed `snapshot\`. No API calls, no keys | step 7 |

---

## Folder layout

```
config.jsonc          The one config file (JSON with // comments)
run.bat, run.sh       Wrappers that build the jar if needed, then run a command
src/main/java/btl/
  config/             Config loading, the confirmFreeTier safety switch
  core/               Shared data types: questions, labels, requests, responses
  model/              ModelClient interface and one class per provider (+ the mock)
  lang/               Languages, digits, month names, unit and "not found" words, text normalising
  gen/                Document generator: plan, render, invariant checks, saving
  grade/              Reply parser, value matchers, quote check, grader, break rate
  check/              Oracle check (keyword search must answer every question)
src/main/resources/templates/en/
                      English paragraph templates, fact sentences, frames, prompt
src/test/java/btl/    Unit tests (JUnit 5)
data/names/           Names, parties and places per script, with spelling variants (for review)
data/translations/    One-time Gemini translations, each marked "needs human review"
data/docs/            Generated documents + ground-truth manifests
results/              Live output (git-ignored)
snapshot/             The only results committed to git; used by `replay`
```

## Build steps

1. Skeleton, Maven wrapper, config, mock model, README. **(done)**
2. English document generator, grader, oracle check, unit tests. No API calls. **(done)**
3. Gemini client, `dry-run`, English pilot at 1K and 4K.
4. One-time translation into Hindi, Hinglish, Marathi and Gujarati, with validation.
5. OpenAI-compatible, Ollama and Claude clients.
6. Prompt-injection variant.
7. Full run in daily chunks, report, CSV, replay snapshot.
