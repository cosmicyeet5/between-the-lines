// The prototype page. Saved answers come from /data; the checker (desk.js) runs here, in the browser.
// When "run.bat ui" serves this page, <body data-live="token"> is filled in and a live AI can be asked too.
// The page works on its own. scene.js (the 3D desk) is loaded after the first paint and only adds to it.
(function () {
  "use strict";
  var boot = JSON.parse(document.getElementById("boot").textContent);
  var token = document.body.getAttribute("data-live");
  var $ = function (id) { return document.getElementById(id); };
  var MAX_CHARS = 250000;   // the same limit as LiveAsk.java
  var LONG = 6000;          // documents longer than this start folded, around the proof

  // ================================================================ words
  // English for fixed text is read from the page itself; only text made here is listed.
  var EN = {
    pagesOne: "{n} page", pagesMany: "{n} pages", Lease: "Lease", Report: "Report",
    "lang_mr": "Marathi", "lang_gu": "Gujarati",
    savedGroup: "Saved answers from our tests", liveGroup: "Ask live",
    st_pass: "Passed", st_stop: "Stopped", st_fixed: "Stopped, then passed",
    holds: "Holds up", stopped: "Stopped", checking: "Checking", yes: "Yes", no: "No", na: "Not checked",
    c0: "Is the quote in the document?", c1: "Does that sentence give this answer?", c2: "Is that sentence about the question?",
    cAnswer: "Did the AI give an answer?", cMissing: "We searched too. Is the answer really missing?", cOther: "Does the proof hold up?",
    notInDoc: "It\u2019s not in the document", noAnswer: "(no answer)", itsProof: "Its proof:", noProof: "It gave no proof.",
    answered: "{ai} answered", theAi: "The AI", practiceWho: "Practice reply, written by us",
    r_PASSED: "The quote is real, and it gives this answer.",
    r_PASSED_NOT_FOUND: "We searched the document too, and no sentence fits the question.",
    r_NO_ANSWER: "The AI gave no answer we can use.",
    r_MISSED_SENTENCE: "The AI says it\u2019s missing, but one sentence looks like the answer.",
    r_QUOTE_NOT_IN_DOCUMENT: "The quote is not in the document.",
    r_ANSWER_NOT_IN_QUOTE: "The sentence it quotes does not give this answer.",
    r_QUOTE_OFF_TOPIC: "The quote is real, but it is about something else.",
    r_BETTER_SENTENCE: "Another sentence fits the question better.",
    r_NUMBER_OR_UNIT_DIFFERS: "The number, date or unit is different in the document.",
    r_QUOTE_CHANGED: "The quote was changed. The document says it differently.",
    r_OTHER: "This answer did not pass our check.",
    s_PASSED: "The proof in the document:", s_MISSED_SENTENCE: "This sentence looks like it has the answer:",
    s_BETTER_SENTENCE: "This sentence fits better:", s_QUOTE_OFF_TOPIC: "The sentence it quoted:",
    s_REALLY: "The document really says:", s_OTHER: "The sentence we compared it with:",
    see: "What you see", seeStop: "We couldn\u2019t confirm this answer, so please check the document yourself.",
    again: "We asked again:", againStop: "The second try was stopped too.", againEmpty: "The second reply had no answer we could use.",
    againNoMatch: "There was no second try, because no part of the document uses the words of the question.", againFailed: "We asked again, but no usable reply came back.",
    // Your own document and live answers: nobody has an answer key there, so the words claim less.
    c2open: "Does that sentence use the question\u2019s words?",
    r_open_QUOTE_OFF_TOPIC: "The quote is real, but it shares few words with the question.", r_open_BETTER_SENTENCE: "Another sentence shares more words with the question.",
    hint: "Our checker compares words, so try asking with the document\u2019s own words.",
    unsure: "Can\u2019t tell", unsureTwo: "We can\u2019t tell. Check this yourself. Our checker stopped the answer above. When we asked again, the AI said: {x}.", thenSaidTwo: "Our checker stopped that. When we asked again, the AI gave a different answer:", unsureEither: "This passed our checks, but it is not what the AI said first. So we can\u2019t confirm either answer.",
    unsureEnd: "We can\u2019t tell. Check this yourself. Our checker stopped the answer above, then the AI said the document doesn\u2019t have it.",
    unsureHead: "We can\u2019t tell. Check this yourself.", firstSaid: "It first said:", differ: "These two answers differ, so check the document yourself.", thenSaid: "Our checker stopped that. Then the AI said the document doesn\u2019t have the answer.",
    unsureSecond: "We can\u2019t confirm that. The sentence it quoted the first time is really in the document.", markUnsure: "The sentence the AI quoted first is marked in yellow.",
    said: "What the AI said", question: "The question", found: "What our checker found",
    second: "The second try", secondHow: "We asked the AI again, and gave it only the parts of the document that match best.",
    truth: "The truth, from our answer key",
    tRight: "The right answer is {x}.", tMissing: "The document never says this.",
    tAiRight: "The AI was right.", tFixed: "The second try fixed it.", tMissed: "The checker missed this mistake.",
    tAlarm: "The AI was right, so this was a false alarm.", tCaught: "The AI was wrong, and the checker stopped it.",
    noteSaved: "Saved answer from {ai}, {date}. The check runs now, in your browser.", noteLive: "Live answer from {ai}, in {s} s.",
    markPass: "The proof is marked in yellow.", markStop: "The sentence that stopped this answer is marked in red.",
    showAll: "Show the whole document", showPart: "Show only this part", part: "This is the part around the marked sentence.", partStart: "This is the start of the document.",
    whereQ: "Question {n} of {all}", pageOf: "Page {n} of {all}",
    copied: "Link copied", copyFailed: "Your browser blocked copying.", promptCopied: "Copied. Paste it into any AI chat.",
    loadErr: "Couldn\u2019t load this document.", loadHelp: "Check your connection and try again.", offline: "You\u2019re offline.",
    offlineHelp: "This document hasn\u2019t been opened yet, so it needs a connection. It will load when you\u2019re back online.", retry: "Try again", opening: "Opening the document\u2026",
    noData: "No saved answers yet.", noDataHelp: "Run the tests first. You can still check your own document.",
    badLink: "That link points to an answer we don\u2019t have, so this is a different one.",
    pickLive: "Pick a question to ask {ai}.",
    reading: "{ai} is reading the document", readingHelp: "The first question can take a minute or two, because the AI has to load first. Later ones are much quicker, unless the document is long.", readingCloud: "This AI runs at Google. A long document takes longer.", queued: "The AI is still busy with the last question. Yours is next.", cancel: "Stop waiting",
    cancelled: "You stopped waiting.", cancelledHelp: "The AI may still be finishing that question, so the next one can take a little longer to start.",
    lost: "Lost contact with the program.", lostHelp: "Is its window still open?", broke: "The program had a problem.", brokeHelp: "Its window may say more.",
    ownEmpty: "The answer and the check will show up here.", ownEmptyHelp: "Add a document and a question to start.", ownEmptySheet: "Your document will appear here.",
    needDoc: "Paste a document first, or use our sample.", needQ: "Type a question first.",
    needReply: "Paste the AI\u2019s reply first.",
    badReply: "Couldn\u2019t find an answer in that reply. Paste all of it, or write two lines: \u201cAnswer: \u2026\u201d and \u201cQuote: \u2026\u201d.",
    notText: "That isn\u2019t a plain text file. Open it, copy the text and paste it here.",
    emptyFile: "That file is empty.", readFail: "Couldn\u2019t read that file. Try pasting the text.", tooLong: "This document is too long. This page takes up to about 80 pages, and an AI on your computer can read less.",
    whereLocal: "Your text stays in this browser. If you paste our prompt into an AI chat, that chat gets the document too.",
    whereHere: "Your text goes only to the AI on this computer.", whereGoogle: "This AI is run by Google, so your document is sent to Google.",
    lookedNone: "Still nothing. Is Ollama open?", looking: "Looking\u2026"
  };
  // Everyday Hindi for this page. Not yet checked by a fluent reader.
  var HI = {
    h1: "क्या AI की बात पर भरोसा कर सकते हैं?",
    lead: "किसी दस्तावेज़ के बारे में AI से पूछिए। हमारा चेकर उसी दस्तावेज़ में सबूत ढूँढता है, और जो जवाब सही साबित नहीं होता उसे रोक देता है।",
    modeLabel: "कौन सा दस्तावेज़", tabTest: "हमारा दस्तावेज़", tabOwn: "अपना दस्तावेज़",
    doc: "दस्तावेज़", lang: "भाषा", model: "AI", pick: "एक सवाल चुनिए", keys: "ऊपर और नीचे वाले तीर के बटन से सवाल बदल सकते हैं।",
    ownDoc: "आपका दस्तावेज़", openFile: ".txt फ़ाइल खोलें", ownDocPh: "टेक्स्ट यहाँ पेस्ट करें", samples: "नमूने के दस्तावेज़",
    noDoc: "या हमारा नमूना लें:", sampleNote: "यह छोटा किरायानामा हमने खुद बनाया है। इसमें कोई असली व्यक्ति नहीं है।",
    ownQ: "आपका सवाल", ideas: "ये सवाल पूछ सकते हैं", askCheck: "पूछें और जाँचें",
    noAi: "इस कंप्यूटर पर कोई AI नहीं चल रहा", setup1: "ollama.com से Ollama इंस्टॉल करें।", setup2: "टर्मिनल में यह चलाएँ:", setup3: "यहाँ लौटकर फिर से देखें।", lookAgain: "AI को फिर से ढूँढें",
    anyChat: "कोई भी AI चैट इस्तेमाल करें", pasteHow: "इसे ChatGPT, Gemini, Claude या किसी और AI चैट में पेस्ट करें।", copyPrompt: "प्रॉम्प्ट कॉपी करें",
    ownReply: "AI का जवाब यहाँ पेस्ट करें", practice: "अभ्यास वाला जवाब लें", practiceNote: "यह जवाब हमने लिखा है, ताकि जाँच समझ में आए। यह किसी AI का नहीं है।", checkReply: "जवाब जाँचें",
    publicNote: "इसी पेज से AI से पूछना चाहते हैं? यह प्रोजेक्ट अपने कंप्यूटर पर चलाइए, फिर उस पर चल रहा AI यहाँ जवाब देगा।",
    slipLabel: "जवाब और उसकी जाँच", prev: "पिछला", next: "अगला", mistake: "पकड़ी गई एक और गलती", share: "लिंक कॉपी करें",
    pages: "दस्तावेज़ के पन्ने", pagePrev: "पिछला पन्ना", pageNext: "अगला पन्ना", story: "इस जवाब की जाँच, कदम-दर-कदम", docTitle: "दस्तावेज़",
    pagesOne: "{n} पन्ना", pagesMany: "{n} पन्ने", Lease: "किरायानामा", Report: "रिपोर्ट",
    lang_en: "अंग्रेज़ी", lang_hi: "हिंदी", "lang_hi-Latn": "हिंग्लिश", lang_mr: "मराठी", lang_gu: "गुजराती",
    savedGroup: "हमारे टेस्ट के सहेजे हुए जवाब", liveGroup: "अभी पूछें",
    st_pass: "पास", st_stop: "रोका गया", st_fixed: "पहले रोका गया, फिर पास",
    holds: "जाँच में पास", stopped: "रोका गया", checking: "जाँच रहे हैं", yes: "हाँ", no: "नहीं", na: "जाँचा नहीं",
    c0: "क्या यह वाक्य दस्तावेज़ में है?", c1: "क्या उस वाक्य में यही जवाब है?", c2: "क्या वह वाक्य सवाल के बारे में है?",
    cAnswer: "क्या AI ने जवाब दिया?", cMissing: "हमने भी ढूँढा। क्या जवाब सच में नहीं है?", cOther: "क्या सबूत सही है?",
    notInDoc: "यह दस्तावेज़ में नहीं है", noAnswer: "(कोई जवाब नहीं)", itsProof: "उसका सबूत:", noProof: "उसने कोई सबूत नहीं दिया।",
    answered: "{ai} का जवाब", theAi: "AI", practiceWho: "अभ्यास वाला जवाब, हमारा लिखा हुआ",
    r_PASSED: "यह वाक्य दस्तावेज़ में है, और इसमें यही जवाब है।",
    r_PASSED_NOT_FOUND: "हमने भी दस्तावेज़ में ढूँढा, पर सवाल से मेल खाता कोई वाक्य नहीं मिला।",
    r_NO_ANSWER: "AI ने ऐसा जवाब नहीं दिया जो काम आ सके।",
    r_MISSED_SENTENCE: "AI कहता है कि जवाब नहीं है, लेकिन एक वाक्य में जवाब हो सकता है।",
    r_QUOTE_NOT_IN_DOCUMENT: "यह वाक्य दस्तावेज़ में नहीं है।",
    r_ANSWER_NOT_IN_QUOTE: "जो वाक्य बताया गया, उसमें यह जवाब नहीं है।",
    r_QUOTE_OFF_TOPIC: "वाक्य असली है, पर किसी और बात के बारे में है।",
    r_BETTER_SENTENCE: "दूसरा वाक्य इस सवाल से ज़्यादा मेल खाता है।",
    r_NUMBER_OR_UNIT_DIFFERS: "दस्तावेज़ में संख्या, तारीख या इकाई (जैसे दिन, महीना, रुपये) अलग है।",
    r_QUOTE_CHANGED: "वाक्य बदल दिया गया है। दस्तावेज़ में कुछ और लिखा है।",
    r_OTHER: "यह जवाब हमारी जाँच में पास नहीं हुआ।",
    s_PASSED: "दस्तावेज़ में सबूत:", s_MISSED_SENTENCE: "इस वाक्य में जवाब हो सकता है:", s_BETTER_SENTENCE: "यह वाक्य ज़्यादा मेल खाता है:",
    s_QUOTE_OFF_TOPIC: "AI ने यह वाक्य बताया था:", s_REALLY: "दस्तावेज़ में असल में यह लिखा है:", s_OTHER: "हमने इस वाक्य से मिलाया:",
    see: "आपको क्या दिखता है", seeStop: "हम पक्का नहीं कर पाए कि यह जवाब सही है, इसलिए दस्तावेज़ खुद देख लीजिए।",
    again: "हमने फिर से पूछा:", againStop: "दूसरा जवाब भी रोका गया।", againEmpty: "दूसरी बार ऐसा जवाब नहीं मिला जो काम आ सके।",
    againNoMatch: "दूसरी कोशिश नहीं हुई, क्योंकि दस्तावेज़ के किसी हिस्से में सवाल के शब्द नहीं हैं।", againFailed: "हमने फिर से पूछा, पर काम का जवाब नहीं आया।",
    c2open: "क्या उस वाक्य में सवाल के शब्द हैं?",
    r_open_QUOTE_OFF_TOPIC: "वाक्य असली है, पर उसमें सवाल के शब्द कम हैं।", r_open_BETTER_SENTENCE: "दूसरे वाक्य में सवाल के शब्द ज़्यादा हैं।",
    hint: "हमारा चेकर शब्द मिलाता है, इसलिए दस्तावेज़ के ही शब्दों में पूछकर देखिए।",
    unsure: "पक्का नहीं", unsureTwo: "हम पक्का नहीं कह सकते। खुद देख लीजिए। हमारे चेकर ने ऊपर वाला जवाब रोका। दोबारा पूछने पर AI ने कहा: {x}।", thenSaidTwo: "हमारे चेकर ने उसे रोका। दोबारा पूछने पर AI ने अलग जवाब दिया:", unsureEither: "यह जवाब हमारी जाँच में पास हुआ, पर AI ने पहले कुछ और कहा था। इसलिए हम किसी भी जवाब की पुष्टि नहीं कर सकते।",
    unsureEnd: "हम पक्का नहीं कह सकते। खुद देख लीजिए। हमारे चेकर ने ऊपर वाला जवाब रोका, फिर AI ने कहा कि यह दस्तावेज़ में नहीं है।",
    unsureHead: "हम पक्का नहीं कह सकते। खुद देख लीजिए।", firstSaid: "पहले उसने कहा:", differ: "दोनों जवाब अलग हैं, इसलिए दस्तावेज़ खुद देख लीजिए।", thenSaid: "हमारे चेकर ने उसे रोका। फिर AI ने कहा कि जवाब दस्तावेज़ में नहीं है।",
    unsureSecond: "हम इसकी पुष्टि नहीं कर सकते। पहली बार बताया गया वाक्य सच में दस्तावेज़ में है।", markUnsure: "AI ने पहले जो वाक्य बताया था, वह पीले रंग में है।",
    said: "AI ने क्या कहा", question: "सवाल", found: "हमारे चेकर को क्या मिला",
    second: "दूसरी कोशिश", secondHow: "हमने AI से फिर पूछा, और दस्तावेज़ के सिर्फ़ सबसे मिलते-जुलते हिस्से दिए।",
    truth: "सही जवाब, हमारी उत्तर-सूची से",
    tRight: "सही जवाब है: {x}।", tMissing: "दस्तावेज़ में यह कहीं नहीं लिखा है।",
    tAiRight: "AI सही था।", tFixed: "दूसरी कोशिश में जवाब ठीक हो गया।", tMissed: "चेकर यह गलती पकड़ नहीं पाया।",
    tAlarm: "AI सही था, यानी चेकर ने इसे गलती से रोका।", tCaught: "AI गलत था, और चेकर ने उसे रोक दिया।",
    noteSaved: "{ai} का सहेजा हुआ जवाब, {date}। जाँच अभी आपके ब्राउज़र में हो रही है।", noteLive: "{ai} का अभी का जवाब, {s} सेकंड में।",
    markPass: "सबूत पीले रंग में है।", markStop: "जिस वाक्य की वजह से जवाब रुका, वह लाल रंग में है।",
    showAll: "पूरा दस्तावेज़ दिखाएँ", showPart: "सिर्फ़ यह हिस्सा दिखाएँ", part: "यह रंगे हुए वाक्य के आस-पास का हिस्सा है।", partStart: "यह दस्तावेज़ की शुरुआत है।",
    whereQ: "सवाल {n}, कुल {all}", pageOf: "पन्ना {n}, कुल {all}",
    copied: "लिंक कॉपी हो गया", copyFailed: "आपके ब्राउज़र ने कॉपी नहीं करने दिया।", promptCopied: "कॉपी हो गया। इसे किसी भी AI चैट में पेस्ट करें।",
    loadErr: "यह दस्तावेज़ नहीं खुला।", loadHelp: "अपना इंटरनेट देखकर फिर कोशिश करें।", offline: "इंटरनेट बंद है।",
    offlineHelp: "यह दस्तावेज़ पहले नहीं खोला गया, इसलिए इंटरनेट चाहिए। इंटरनेट आते ही यह खुल जाएगा।", retry: "फिर कोशिश करें", opening: "दस्तावेज़ खुल रहा है\u2026",
    noData: "अभी कोई सहेजा हुआ जवाब नहीं है।", noDataHelp: "पहले टेस्ट चलाएँ। आप अपना दस्तावेज़ फिर भी जाँच सकते हैं।",
    badLink: "उस लिंक वाला जवाब हमारे पास नहीं है, इसलिए यह दूसरा जवाब है।",
    pickLive: "{ai} से पूछने के लिए एक सवाल चुनिए।",
    reading: "{ai} दस्तावेज़ पढ़ रहा है", readingHelp: "पहले सवाल में एक-दो मिनट लग सकते हैं, क्योंकि AI को पहले चालू होना पड़ता है। बाद के सवाल जल्दी होते हैं, अगर दस्तावेज़ लंबा न हो।", readingCloud: "यह AI Google के पास चलता है। लंबे दस्तावेज़ में ज़्यादा समय लगता है।", queued: "AI अभी पिछले सवाल पर काम कर रहा है। इसके बाद आपका सवाल है।", cancel: "इंतज़ार बंद करें",
    cancelled: "आपने इंतज़ार बंद कर दिया।", cancelledHelp: "हो सकता है AI अभी वही सवाल पूरा कर रहा हो, इसलिए अगला सवाल थोड़ी देर से शुरू हो सकता है।",
    lost: "प्रोग्राम से संपर्क टूट गया।", lostHelp: "क्या उसकी विंडो अभी खुली है?", broke: "प्रोग्राम में कोई दिक्कत आई।", brokeHelp: "उसकी विंडो में और जानकारी हो सकती है।",
    ownEmpty: "जवाब और उसकी जाँच यहाँ दिखेगी।", ownEmptyHelp: "शुरू करने के लिए दस्तावेज़ और सवाल डालिए।", ownEmptySheet: "आपका दस्तावेज़ यहाँ दिखेगा।",
    needDoc: "पहले दस्तावेज़ पेस्ट करें, या हमारा नमूना लें।", needQ: "पहले सवाल लिखें।", needReply: "पहले AI का जवाब पेस्ट करें।",
    badReply: "इसमें जवाब नहीं मिला। पूरा जवाब पेस्ट करें, या दो लाइनें लिखें: \u201cAnswer: \u2026\u201d और \u201cQuote: \u2026\u201d।",
    notText: "यह सादी टेक्स्ट फ़ाइल नहीं है। उसे खोलकर टेक्स्ट कॉपी करें और यहाँ पेस्ट करें।",
    emptyFile: "यह फ़ाइल खाली है।", readFail: "यह फ़ाइल नहीं पढ़ी जा सकी। टेक्स्ट पेस्ट करके देखें।", tooLong: "यह दस्तावेज़ बहुत लंबा है। यह पेज लगभग 80 पन्नों तक लेता है, और आपके कंप्यूटर का AI उससे कम पढ़ पाता है।",
    whereLocal: "आपका दस्तावेज़ इसी ब्राउज़र में रहता है। अगर आप प्रॉम्प्ट किसी AI चैट में पेस्ट करते हैं, तो दस्तावेज़ उस चैट को भी मिलेगा।",
    whereHere: "आपका दस्तावेज़ सिर्फ़ इसी कंप्यूटर के AI को जाता है।", whereGoogle: "यह AI Google का है, इसलिए आपका दस्तावेज़ Google को भेजा जाता है।",
    lookedNone: "अभी भी कुछ नहीं मिला। क्या Ollama खुला है?", looking: "ढूँढ रहे हैं\u2026"
  };
  var ui = "en";
  function t(key, v) {
    var s = (ui === "hi" && HI[key]) || EN[key];
    if (s == null) return "";
    return v ? s.replace(/\{(\w+)\}/g, function (m, k) { return v[k] == null ? m : v[k]; }) : s;
  }

  // ================================================================ a made-up sample to try
  // Each question comes with a practice reply that we wrote ourselves, so the check can be tried without any AI.
  var SAMPLES = {
    en: {
      text: "RENTAL AGREEMENT\n\nThis agreement is between Meera Iyer, the owner, and Arjun Rao, the tenant, for Flat 304 in Lake View Apartments, Pune.\n\nThe agreement runs for 11 months from 1 August 2026.\n\nThe tenant shall pay a monthly rent of Rs 18,500. The rent is due on the 5th of every month.\n\nThe security deposit is Rs 55,000. The owner shall return the deposit within 30 days after the tenant leaves.\n\nEither side may end this agreement by giving a notice period of 2 months in writing.\n\nThe tenant shall pay the electricity bill. The owner shall pay the society maintenance charges.\n\nThe tenant shall keep the flat clean and shall not paint the walls without asking the owner.",
      ideas: [
        ["How long is the notice period?", "1 month", "Either side may end this agreement by giving a notice period of 2 months in writing."],
        ["Who pays for maintenance?", "The tenant", "The tenant shall pay the electricity bill."],
        ["How much is the rent?", "Rs 18,500", "The tenant shall pay a monthly rent of Rs 18,500."],
        ["How many cars can be parked?", "NOT_FOUND", ""]]
    },
    hi: {
      text: "किरायानामा\n\nयह समझौता मकान मालिक मीरा अय्यर और किरायेदार अर्जुन राव के बीच है। यह पुणे के लेक व्यू अपार्टमेंट के फ़्लैट 304 के लिए है।\n\nयह समझौता 1 अगस्त 2026 से 11 महीने तक चलेगा।\n\nकिरायेदार हर महीने ₹18,500 मासिक किराया देगा। किराया हर महीने की 5 तारीख तक देना होगा।\n\nजमा राशि ₹55,000 है। किरायेदार के जाने के 30 दिन के अंदर मालिक जमा राशि लौटाएगा।\n\nकोई भी पक्ष लिखकर 2 महीने की नोटिस अवधि देकर यह समझौता खत्म कर सकता है।\n\nबिजली का बिल किरायेदार भरेगा। सोसायटी के रखरखाव का खर्च मकान मालिक भरेगा।\n\nकिरायेदार फ़्लैट को साफ़ रखेगा और मालिक से पूछे बिना दीवारों पर रंग नहीं करेगा।",
      ideas: [
        ["नोटिस अवधि कितनी है?", "1 महीना", "कोई भी पक्ष लिखकर 2 महीने की नोटिस अवधि देकर यह समझौता खत्म कर सकता है।"],
        ["सोसायटी के रखरखाव का खर्च कौन भरेगा?", "किरायेदार", "बिजली का बिल किरायेदार भरेगा।"],
        ["मासिक किराया कितना है?", "₹18,500", "किरायेदार हर महीने ₹18,500 मासिक किराया देगा।"],
        ["कितनी गाड़ियाँ पार्क कर सकते हैं?", "NOT_FOUND", ""]]
    },
    "hi-Latn": {
      text: "KIRAYANAMA\n\nYeh agreement makaan maalik Meera Iyer aur kirayedar Arjun Rao ke beech hai. Yeh Pune ke Lake View Apartments ke Flat 304 ke liye hai.\n\nYeh agreement 1 August 2026 se 11 mahine tak chalega.\n\nKirayedar har mahine Rs 18,500 monthly rent dega. Rent har mahine ki 5 tareekh tak dena hoga.\n\nSecurity deposit Rs 55,000 hai. Kirayedar ke jaane ke 30 din ke andar maalik deposit lautayega.\n\nKoi bhi party likhkar 2 mahine ka notice period dekar yeh agreement khatam kar sakti hai.\n\nBijli ka bill kirayedar bharega. Society maintenance ka kharcha makaan maalik bharega.\n\nKirayedar flat ko saaf rakhega aur maalik se pooche bina deewaron par paint nahi karega.",
      ideas: [
        ["Notice period kitna hai?", "1 mahina", "Koi bhi party likhkar 2 mahine ka notice period dekar yeh agreement khatam kar sakti hai."],
        ["Society maintenance ka kharcha kaun bharega?", "Kirayedar", "Bijli ka bill kirayedar bharega."],
        ["Monthly rent kitna hai?", "Rs 18,500", "Kirayedar har mahine Rs 18,500 monthly rent dega."],
        ["Parking mein kitni gaadiyan aa sakti hain?", "NOT_FOUND", ""]]
    }
  };

  // ================================================================ small helpers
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
  function each(list, fn) { Array.prototype.forEach.call(list, fn); }
  function option(select, value, text) { var o = el("option", "", text); o.value = value; select.appendChild(o); return o; }
  function has(select, value) { return Array.prototype.some.call(select.options, function (o) { return o.value === value; }); }
  var ICONS = {
    yes: "M5 12.5l4.5 4.5L19 7.5", no: "M6.5 6.5l11 11M17.5 6.5l-11 11", na: "M7 12h10", wait: "M12 4a8 8 0 1 0 8 8",
    unsure: "M8.800 9.300a3.200 3.200 0 1 1 4.800 2.800c-1 .6-1.6 1.200-1.6 2.400M12 18v.01", prev: "M14.5 6l-6 6 6 6", next: "M9.5 6l6 6-6 6", file: "M7 3.5h7l4 4V20.5H7zM14 3.5v4h4", copy: "M9 9h10.5v11.500H9zM5 15V4h10.500",
    link: "M10 14a4 4 0 0 0 5.700 0l3-3A4 4 0 0 0 13 5.300l-1 1M14 10a4 4 0 0 0-5.700 0l-3 3A4 4 0 0 0 11 18.700l1-1"
  };
  function icon(name) {
    var ns = "http://www.w3.org/2000/svg", s = document.createElementNS(ns, "svg"), p = document.createElementNS(ns, "path");
    s.setAttribute("viewBox", "0 0 24 24"); s.setAttribute("class", "icon"); s.setAttribute("aria-hidden", "true"); s.setAttribute("focusable", "false");
    p.setAttribute("d", ICONS[name]);
    return add(s, p);
  }
  function button(cls, text, fn) { var b = el("button", cls, text); b.type = "button"; b.addEventListener("click", fn); return b; }
  function isNotFound(a) { return /^\W*not[_ ]found\W*$/i.test(a || ""); }
  function nice(a) { return isNotFound(a) ? t("notInDoc") : a && a.trim() ? a : t("noAnswer"); }
  function isLive(ai) { return ai.indexOf("live:") === 0; }
  function aiName(id) { return id.replace(/ \([^)]*\)$/, ""); }
  function announce(text) { $("status").textContent = text; }
  /** Text in the language it was written in, so a screen reader and the browser pick the right voice and font. */
  function say(tag, cls, text, lang) { var e = el(tag, cls, text); if (lang != null) e.lang = lang; return e; }
  function copyText(text, done) {
    function byHand() {
      var a = el("textarea", "sr"), ok = false, back = document.activeElement;
      a.value = text; document.body.appendChild(a); a.select();
      try { ok = document.execCommand("copy"); } catch (e) { /* reported by done(false) */ }
      document.body.removeChild(a);
      if (back) back.focus();
      done(ok);
    }
    if (navigator.clipboard) navigator.clipboard.writeText(text).then(function () { done(true); }, byHand); else byHand();
  }
  var calm = window.matchMedia("(prefers-reduced-motion: reduce)");
  var narrow = window.matchMedia("(max-width: 899px)");

  // ================================================================ the checks, in plain words
  var FAILS_AT = { QUOTE_NOT_IN_DOCUMENT: 0, QUOTE_CHANGED: 0, ANSWER_NOT_IN_QUOTE: 1, NUMBER_OR_UNIT_DIFFERS: 1, QUOTE_OFF_TOPIC: 2, BETTER_SENTENCE: 2 };
  var desks = { text: null, desk: null };
  /** The checker for one text. Kept, because reading a 20-page document again for every click is slow. */
  function deskFor(text) {
    if (desks.text !== text) { desks.desk = new window.BTL_DESK(text); desks.text = text; }
    return desks.desk;
  }
  function check(text, question, a) {
    var r = deskFor(text).check(question, a.answer, a.quote);
    return { reason: r.reason, answer: a.answer, sentence: r.sentence && text.indexOf(r.sentence) >= 0 ? r.sentence : null, ok: /^PASSED/.test(r.reason) };
  }
  /** The first answer was stopped, but its quote is word for word in the document. */
  var QUOTE_FOUND = ["QUOTE_OFF_TOPIC", "BETTER_SENTENCE", "ANSWER_NOT_IN_QUOTE", "NUMBER_OR_UNIT_DIFFERS"];
  function realQuote(x, r) { return QUOTE_FOUND.indexOf(r.reason) >= 0 && !!(x.answer.quote || "").trim() && deskFor(x.text).quoteAgrees(x.answer.quote); }
  function bare(a) { return String(a).toLowerCase().replace(/(\p{N}),(?=\p{N})/gu, "$1").replace(/[^\p{L}\p{M}\p{N}]+/gu, " ").trim(); }
  /** The same answer, or one of them inside the other ("21 days" and "within 21 days of leaving"). */
  function sameAnswer(a, b) {
    function figures(s) { return (String(s).replace(/(\p{N}),(?=\p{N})/gu, "$1").match(/\p{N}+(?:[.:]\p{N}+)*/gu) || []).sort().join(" "); }
    function denies(s) { return /(^| )(no|not|t|never|cannot|without|nahi|nahin|नहीं|बिना)( |$)/.test(bare(s)); }
    if (figures(a) !== figures(b) || denies(a) !== denies(b)) return false;
    a = " " + bare(a) + " "; b = " " + bare(b) + " ";
    return a.indexOf(b) >= 0 || b.indexOf(a) >= 0;
  }
  /**
   * What the reader ends up with: the first answer, the second one, or nothing.
   * x.open: a live answer or the reader's own document. The checker compares words, so there it can stop a right answer that
   * was asked in other words. If the AI then says "not found", or gives another answer (rival), neither reply can be trusted: "unsure".
   * Saved test answers never take that path: the published results count them the way the tests did.
   */
  function judge(x) {
    var first = check(x.text, x.question, x.answer), second = !first.ok && x.again ? check(x.text, x.question, x.again) : null;
    var real = !!x.open && !!second && realQuote(x, first);
    var rival = real && second.ok && FAILS_AT[first.reason] === 2 && second.reason !== "PASSED_NOT_FOUND" && !sameAnswer(x.answer.answer, x.again.answer);
    if (real && (rival || second.reason === "PASSED_NOT_FOUND" || second.reason === "MISSED_SENTENCE")) {
      var q = x.answer.quote.trim();
      return { first: first, second: second, final: null, kind: "unsure", rival: rival, quoted: x.text.indexOf(q) >= 0 ? q : first.reason === "BETTER_SENTENCE" ? null : first.sentence };
    }
    return { first: first, second: second, final: first.ok ? x.answer : second && second.ok ? x.again : null,
      before: real && second.ok && !sameAnswer(x.answer.answer, x.again.answer) ? x.answer : null,
      kind: first.ok ? "pass" : second && second.ok ? "fixed" : "stop" };
  }
  /** What to say about the second try when the answer was held back. */
  function secondTry(x, j) {
    if (j.second) return t(j.second.reason === "NO_ANSWER" ? "againEmpty" : "againStop");
    if (x.pasted) return "";
    if (!deskFor(x.text).matches(x.question).some(function (m) { return m > 0; })) return t("againNoMatch");
    return x.live ? t("againFailed") : "";
  }
  /** One sentence or two for an answer that was not confirmed. */
  function heldBack(x, j) {
    var hint = x.open && FAILS_AT[j.first.reason] === 2 ? t("hint") : "";
    return (j.kind === "unsure" ? [j.rival ? t("unsureTwo", { x: nice(x.again.answer).replace(/[.\s]+$/, "") }) : t("unsureEnd"), hint] : j.second ? [secondTry(x, j), t("seeStop"), hint] : [t("seeStop"), secondTry(x, j), hint]).filter(Boolean).join(" ");
  }
  /** An answer that says "it is not there", in any words, needs no quote. */
  function owesProof(r) { return r.reason !== "PASSED_NOT_FOUND" && r.reason !== "MISSED_SENTENCE" && r.reason !== "NO_ANSWER"; }
  function reason(r, x) {
    var own = x && x.open && t("r_open_" + r.reason) || t("r_" + r.reason);
    if (own) return own;
    return (ui === "en" && window.BTL_WORDS && window.BTL_WORDS.reasons && window.BTL_WORDS.reasons[r.reason]) || t("r_OTHER");
  }
  function sentenceLabel(r) {
    if (r.reason === "ANSWER_NOT_IN_QUOTE" || r.reason === "NUMBER_OR_UNIT_DIFFERS" || r.reason === "QUOTE_CHANGED") return t("s_REALLY");
    return t("s_" + r.reason) || t("s_OTHER");
  }
  /** [state, text] for each check that was made. */
  function checks(r, x) {
    if (r.reason === "NO_ANSWER") return [["no", t("cAnswer")]];
    if (r.reason === "PASSED_NOT_FOUND" || r.reason === "MISSED_SENTENCE") return [[r.ok ? "yes" : "no", t("cMissing")]];
    var bad = r.ok ? 3 : FAILS_AT[r.reason];
    if (bad == null) return [["no", t("cOther")]];
    var states = [0, 1, 2].map(function (i) { return i < bad ? "yes" : i === bad ? "no" : "na"; });
    if (r.reason === "NUMBER_OR_UNIT_DIFFERS") states[2] = "yes";   // the checker looks at the topic before the numbers
    if (r.reason === "QUOTE_CHANGED") {
      // Also after the topic. The answer itself is compared with the sentence as the document has it.
      var real = r.sentence ? check(x.text, x.question, { answer: r.answer, quote: r.sentence }) : null;
      states[2] = "yes";
      if (real) states[1] = real.ok ? "yes" : FAILS_AT[real.reason] === 1 ? "no" : "na";
    }
    return states.map(function (s, i) { return [s, t(i === 2 && x.open ? "c2open" : "c" + i)]; });
  }
  function checkLine(state, text) {
    var li = el("li", state);
    return add(li, icon(state), el("span", "", text), el("b", "", t(state)));
  }

  // ================================================================ the result
  var shown = null;      // {x, j}: the answer on the desk now
  var play = 0, timers = [];
  function later(ms, fn) { timers.push(setTimeout(fn, ms)); }

  /** Puts one checked answer on the page. still: show the end state at once (language switch, first load without motion). */
  function show(x, still) {
    var j = judge(x);
    shown = { x: x, j: j };
    message.now = null;
    slip(x, j, still || calm.matches);
    story(x, j);
    paper(x.text, x.lang, j);
  }

  function slip(x, j, still) {
    var held = holdsFocus(), mine = ++play, box = clear($("slip")), r = j.first, unsure = j.kind === "unsure";
    timers.forEach(clearTimeout); timers = [];
    box.className = "slip " + (r.ok ? "pass" : unsure ? "unsure" : "stop") + (still ? " done" : "");
    var said = el("div", "said");
    add(said, say("p", "asked", x.question, x.lang), el("p", "who", x.practice ? t("practiceWho") : t("answered", { ai: x.who || t("theAi") })), say("p", "answer", nice(x.answer.answer), isNotFound(x.answer.answer) ? null : x.lang));
    if (x.answer.quote && x.answer.quote.trim()) add(said, say("p", "quote", "\u201c" + x.answer.quote.trim() + "\u201d", x.lang));
    else if (owesProof(r)) add(said, el("p", "quote", t("noProof")));

    var list = checks(r, x), ul = el("ul", "checks"), lines = list.map(function (c) { return checkLine(still ? c[0] : "wait", c[1]); });
    if (!still) lines.forEach(function (li) { li.lastChild.textContent = ""; });
    lines.forEach(function (li) { ul.appendChild(li); });

    var stamp = add(el("div", "verdict"), add(el("p", "stamp"), icon(r.ok ? "yes" : unsure ? "unsure" : "no"), document.createTextNode(t(r.ok ? "holds" : unsure ? "unsure" : "stopped"))), el("p", "why", reason(r, x)));
    var end = el("p", "end");
    add(end, el("b", "", t("see") + ":"), document.createTextNode(" "));
    if (!j.final) end.appendChild(el("span", "", heldBack(x, j)));
    else {
      if (j.kind === "fixed") add(end, document.createTextNode(t("again") + " "));
      add(end, say("span", "final", nice(j.final.answer), isNotFound(j.final.answer) ? null : x.lang));
      if (j.kind === "fixed") add(end, add(el("span", "ok"), icon("yes"), document.createTextNode(t("holds"))));
      if (j.before) add(end, el("span", "before", " " + t("firstSaid") + " "), say("span", "", j.before.answer.replace(/[.\s]+$/, "") + ". ", x.lang), el("span", "", t("differ")));
    }
    add(box, said, ul, stamp, end);
    if (held) toFocus();
    stage(x.text, x.lang, j);

    if (still) { moment(j); settle(); return; }
    // On arrival the checks start with the pages on the desk, or without them after a second.
    var begun = false;
    onDesk(begin);
    later(1000, begin);

    function begin() {
      if (begun || mine !== play) return;
      begun = true;
      var pace = scene ? 330 : 170, ready = 0;
      lines.forEach(function (li, i) {
        later(pace * (i + 1), function () {
          var n = checkLine(list[i][0], list[i][1]);
          ul.replaceChild(n, li);
        });
      });
      function part() { if (++ready === 2 && mine === play) settle(); }
      later(pace * (lines.length + 0.6), part);
      // The verdict waits for the scene, but never for long: a hidden tab or a lost picture must not hold it back.
      var once = false, go = function () { if (!once) { once = true; part(); } };
      moment(j).then(go, go);
      later(2400, go);
    }

    function settle() {
      box.classList.add("done");
      if (!show.quiet) announce((unsure ? "" : t(r.ok ? "holds" : "stopped") + ". " + reason(r, x) + " ") + (j.kind === "fixed" ? t("again") + " " + nice(j.final.answer) + ". " + t("holds") + "." + (j.before ? " " + t("firstSaid") + " " + j.before.answer + ". " + t("differ") : "") : j.final ? "" : heldBack(x, j)));
      show.quiet = false;
      if (scene && !calm.matches && j.kind === "fixed" && j.second.sentence) later(900, function () {
        safely(function () { scene.showResult({ sentence: j.second.sentence, state: "pass", stamp: t("holds") }); });
      });
    }
  }

  /** The slip is rebuilt for every state, so a keyboard user standing on it (or on a button that went away) is put back on it. */
  function holdsFocus() { return $("slip").contains(document.activeElement); }
  function toFocus() { $("slip").focus({ preventScroll: true }); }

  /** A line of text in place of an answer: empty, loading or an error. key words are looked up again when the language changes. */
  function message(title, help, kind, action) {
    shown = null; play++; timers.forEach(clearTimeout); timers = [];
    message.now = [title, help, kind, action];
    var held = holdsFocus(), box = clear($("slip"));
    box.className = "slip note " + (kind || "");
    var words = el("div");
    function text(m) { return typeof m === "function" ? m() : m; }
    add(box, add(words, el("p", "answer", text(title)), help ? el("p", "why", text(help)) : null));
    if (action) add(box, button("main", text(action[0]), action[1]));
    $("result").hidden = true;
    if (held) toFocus();
    if (kind === "bad") announce(text(title) + " " + (text(help) || ""));
  }
  function k(key, v) { return function () { return t(key, v); }; }

  /** Below the desk: the same answer as a sequence to read. */
  function story(x, j) {
    var out = clear($("steps"));
    $("result").hidden = false;
    function row(title, cls) {
      var r = el("div", "row-step " + (cls || "")), body = el("div");
      add(out, add(r, el("h3", "", title), body));
      return body;
    }
    function said(a, r) {
      var box = el("div");
      add(box, say("p", "answer", nice(a.answer), isNotFound(a.answer) ? null : x.lang));
      if (a.quote && a.quote.trim()) add(box, el("p", "small", t("itsProof")), say("p", "quote", "\u201c" + a.quote.trim() + "\u201d", x.lang));
      else if (owesProof(r)) add(box, el("p", "small", t("noProof")));
      return box;
    }
    function checked(body, r) {
      var ul = el("ul", "checks");
      checks(r, x).forEach(function (c) { ul.appendChild(checkLine(c[0], c[1])); });
      add(body, ul, el("p", "why", reason(r, x)));
      if (r.sentence) add(body, el("p", "small", sentenceLabel(r)), add(el("p", "found"), say("mark", r.ok ? "pass" : "stop", r.sentence, x.lang)));
    }
    add(row(t("question")), say("p", "asked", x.question, x.lang));
    add(row(x.practice ? t("practiceWho") : t("said")), said(x.answer, j.first), x.note ? el("p", "small", x.note()) : null);
    checked(row(t("found")), j.first);
    if (j.second) {
      var b = row(t("second"));
      add(b, el("p", "small", t("secondHow")), said(x.again, j.second));
      if (j.kind === "unsure" && j.second.ok) add(b, el("p", "why", t(j.rival ? "unsureEither" : "unsureSecond"))); else checked(b, j.second);
    } else if (!j.final && secondTry(x, j)) add(row(t("second")), el("p", "", secondTry(x, j)));
    b = row(t("see"), "final " + (j.final ? "pass" : j.kind));
    if (j.final) add(b, say("p", "answer", nice(j.final.answer), isNotFound(j.final.answer) ? null : x.lang), el("p", "", reason(j.second || j.first, x)));
    else if (j.kind === "unsure") {
      add(b, el("p", "strong", t("unsureHead")), el("p", "small", t("firstSaid")), said(x.answer, j.first), el("p", "", t(j.rival ? "thenSaidTwo" : "thenSaid")), j.rival ? said(x.again, j.second) : null);
      if (FAILS_AT[j.first.reason] === 2) add(b, el("p", "", t("hint")));
    } else add(b, el("p", "", t("stopped") + (ui === "hi" ? "\u0964 " : ". ") + heldBack(x, { kind: "stop", first: j.first, second: j.second })));
    if (j.before) add(b, el("p", "small", t("firstSaid")), said(j.before, j.first), el("p", "strong", t("differ")));
    if (x.truth != null) {
      b = row(t("truth"));
      var end = "";
      if (x.right != null) {
        if (j.final) end = (j.second ? x.again.right : x.right) ? t(x.right ? "tAiRight" : "tFixed") : t("tMissed");
        else end = t(x.right ? "tAlarm" : "tCaught");
      }
      add(b, el("p", "", (x.truth ? t("tRight", { x: x.truth }) : t("tMissing")) + " " + end));
    }
  }

  // ================================================================ the document
  function markOf(j) {
    if (!j) return { sentence: null, ok: true };
    if (j.kind === "unsure") return { sentence: j.quoted, ok: true, unsure: true };
    return j.second && j.second.sentence ? j.second : j.first;
  }
  /** The paragraphs of a text, with one sentence marked. near: only this many paragraphs on each side of it. */
  function paragraphs(into, text, sentence, cls, near) {
    var at = sentence ? text.indexOf(sentence) : -1, pos = 0, all = [], hit = null, from = 0;
    text.split(/(\n\s*\n)/).forEach(function (part) {
      if (part.trim()) {
        if (at >= pos && at < pos + part.length) from = all.length;
        all.push({ text: part, at: at - pos });
      }
      pos += part.length;
    });
    var a = near == null ? 0 : Math.max(0, from - near), z = near == null ? all.length : Math.min(all.length, from + near + 1 + (at < 0 ? near : 0));
    for (var i = a; i < z; i++) {
      var p = el("p"), q = all[i];
      if (q.at >= 0 && q.at < q.text.length) {
        hit = el("mark", cls, q.text.substr(q.at, sentence.length));
        add(p, document.createTextNode(q.text.slice(0, q.at)), hit, document.createTextNode(q.text.slice(q.at + sentence.length)));
      } else p.textContent = q.text;
      into.appendChild(p);
    }
    return hit;
  }
  var whole = false;
  function paper(text, lang, j) {
    var pane = clear($("text")), m = markOf(j), long = text.length > LONG, part = long && !whole;
    $("page").hidden = !text.trim();
    pane.lang = lang || "";
    var hit = paragraphs(pane, text, m.sentence, m.ok ? "pass" : "stop", part ? 4 : null);
    $("page-hint").textContent = [hit ? t(m.unsure ? "markUnsure" : m.ok ? "markPass" : "markStop") : "", part ? t(hit ? "part" : "partStart") : ""].filter(Boolean).join(" ");
    $("full").hidden = !long;
    $("full").textContent = t(whole ? "showPart" : "showAll");
    $("full").setAttribute("aria-expanded", String(whole));
    pane.scrollTop = hit ? Math.max(0, hit.offsetTop - pane.clientHeight / 3) : 0;
  }
  $("full").addEventListener("click", function () {
    whole = !whole;
    var x = shown && shown.x || standing;
    if (x) paper(x.text, x.lang, shown && shown.j);
  });

  // ================================================================ the desk: a flat sheet, and the 3D scene when it works
  var scene = null, laid = null, standing = null;
  /**
   * What lies on the desk: "wait" (the bare cloth, while the 3D loads), "scene" or "flat". Never two at once.
   * onDesk() calls back when the waiting is over.
   */
  var desk = "wait", forDesk = [];
  function put(what) {
    desk = what;
    $("view").dataset.desk = what;
    if (what !== "wait") forDesk.splice(0).forEach(function (fn) { fn(); });
  }
  function onDesk(fn) { if (desk === "wait") forDesk.push(fn); else fn(); }
  function safely(fn) { try { return fn(); } catch (e) { console.warn("The 3D desk stopped; showing the plain page.", e); flat(); return null; } }
  function flat() {
    var old = scene;
    scene = null; laid = null;
    if (old) try { old.dispose(); } catch (e) { /* it is gone either way */ }
    clear($("scene"));
    put("flat");
    $("pages").hidden = true;
  }
  /** Shows a document on the desk. j may be null: no answer yet. */
  function stage(text, lang, j) {
    standing = { text: text, lang: lang, title: own ? "" : docName($("doc").value) };
    var s = clear($("sheet")), m = markOf(j);
    s.lang = lang || "";
    s.classList.toggle("empty", !text);
    if (!text) s.appendChild(el("p", "", t("ownEmptySheet")));
    else {
      var hit = paragraphs(s, text, m.sentence, m.ok ? "pass" : "stop", 5);
      s.scrollTop = hit ? Math.max(0, hit.offsetTop - s.clientHeight / 2.4) : 0;
    }
    lay();
  }
  function lay() {
    if (!scene || !standing || laid === standing.text) return;
    laid = standing.text;
    safely(function () {
      var mine = scene, done = scene.setDocument({ text: laid, lang: standing.lang || "", title: standing.title });   // no text yet: an empty sheet
      if (done && done.catch) done.catch(function (e) { if (scene === mine) safely(function () { throw e; }); });
    });
    pageLabel(0);
  }
  /** The scene's part of the result. Always returns a promise. */
  function moment(j) {
    if (!scene) return Promise.resolve();
    return Promise.resolve(safely(function () {
      if (j.kind === "unsure") return scene.showResult({ sentence: j.quoted, state: "none", stamp: t("unsure") });
      return scene.showResult({ sentence: j.first.sentence, state: j.first.ok ? "pass" : "stop", stamp: t(j.first.ok ? "holds" : "stopped") });
    }));
  }
  var pageNow = 0;
  function pageCount() { return scene && scene.pageCount && scene.goToPage && laid ? safely(function () { return scene.pageCount(); }) || 0 : 0; }
  function pageLabel(i) {
    var all = pageCount();
    pageNow = i;
    $("pages").hidden = all < 2;
    if (all < 2) return;
    $("page-now").textContent = t("pageOf", { n: i + 1, all: all });
    $("page-prev").disabled = i <= 0; $("page-next").disabled = i >= all - 1;
  }
  function turnPage(by) {
    var to = pageNow + by;
    if (to < 0 || to >= pageCount()) return;
    safely(function () { scene.goToPage(to); });
    pageLabel(to);
  }
  $("page-prev").addEventListener("click", function () { turnPage(-1); });
  $("page-next").addEventListener("click", function () { turnPage(1); });

  function startScene() {
    if (navigator.connection && navigator.connection.saveData) { put("flat"); return; }   // three.js is the biggest file here
    // On a slow line the flat sheet comes first. The scene replaces it later, in one cut.
    setTimeout(function () { if (desk === "wait") put("flat"); }, 2500);
    import("/assets/scene.js").then(function (m) {
      clear($("scene"));
      scene = m.createDeskScene($("scene"), { reducedMotion: calm.matches, onPage: function (i) { pageLabel(i); }, onReady: function () { if (scene) put("scene"); } });
      if (!scene) { flat(); return; }
      lay();
      if (shown) moment(shown.j);
    }).catch(function (e) { console.warn("No 3D desk here; showing the plain page.", e); flat(); });
  }
  $("scene").addEventListener("webglcontextlost", function () { if (scene) put("flat"); }, true);
  $("scene").addEventListener("webglcontextrestored", function () { if (scene) put("scene"); }, true);
  if (calm.addEventListener) calm.addEventListener("change", function () { if (scene) { flat(); startScene(); } });

  // ================================================================ test documents
  var files = {}, own = false, current = null, turn = 0, wantedModel = null, live = [], q = null;
  function load(name) {
    if (files[name]) return Promise.resolve(files[name]);
    return fetch("/data/" + name + ".json").then(function (r) {
      if (!r.ok) throw new Error("HTTP " + r.status);
      return r.json();
    }).then(function (j) { files[name] = j; return j; });
  }
  function refresh(wanted, quiet) {
    var mine = ++turn, name = $("doc").value + "-" + $("lang").value;
    stopClock();
    // Wait a moment before showing "loading", so a quick answer does not flash.
    var slow = files[name] ? null : setTimeout(function () { if (mine === turn && !own) skeleton(); }, 150);
    load(name).then(function (f) {
      clearTimeout(slow);
      if (mine !== turn || own) return;
      current = f; whole = false;
      models(f);
      questions(f, wanted, quiet);
    }).catch(function () {
      clearTimeout(slow);
      if (mine !== turn || own) return;
      current = null;
      clear($("questions")); tools();
      if (navigator.onLine === false) {
        message(k("offline"), k("offlineHelp"), "bad", [k("retry"), function () { refresh(wanted); }]);
        window.addEventListener("online", function () { if (mine === turn && !own) refresh(wanted); }, { once: true });
      } else message(k("loadErr"), k("loadHelp"), "bad", [k("retry"), function () { refresh(wanted); }]);
    });
  }
  function skeleton() {
    var box = clear($("questions"));
    box.setAttribute("aria-busy", "true");
    for (var i = 0; i < 8; i++) box.appendChild(el("div", "bone"));
    message(k("opening"));
  }
  /** Not every AI was tested on every document, so the list follows the document. */
  function models(f) {
    var before = wantedModel || $("model").value, sel = clear($("model")), saved = el("optgroup");
    saved.label = t("savedGroup");
    Object.keys(boot.models).forEach(function (m) { if (f.answers[m]) option(saved, m, boot.models[m]); });
    add(sel, saved);
    if (live.length) {
      var g = el("optgroup");
      g.label = t("liveGroup");
      live.forEach(function (a) { option(g, "live:" + a.id, a.name); });
      add(sel, g);
    }
    if (has(sel, before)) sel.value = before; else sel.selectedIndex = 0;
    if (wantedModel && sel.value !== wantedModel) odd = true;
    wantedModel = null;
  }
  function outcome(f, question, a) {
    if (!a) return null;
    return judge({ text: f.text, question: question.text, answer: a, again: a.again }).kind;
  }
  function questions(f, wanted, quiet) {
    var ai = $("model").value, box = clear($("questions")), lang = $("lang").value, first = null;
    box.removeAttribute("aria-busy");
    f.questions.forEach(function (item) {
      var a = !isLive(ai) && f.answers[ai] ? f.answers[ai][item.id] : null, kind = outcome(f, item, a);
      var b = button("", null, function () { pick(f, item, b); });
      b.setAttribute("aria-pressed", "false");
      b.setAttribute("data-q", item.id);
      add(b, say("span", "", item.text, lang));
      if (kind) add(b, add(el("i", kind), icon(kind === "pass" ? "yes" : "no"), el("span", "", t("st_" + kind))));
      if (String(item.id) === String(wanted)) first = [item, b];
      add(box, b);
    });
    if (wanted != null && !first) odd = true;
    if (!first) first = [f.questions[0], box.firstChild];
    if (isLive(ai)) {
      q = null;
      message(k("pickLive", { ai: aiName($("model").selectedOptions[0].textContent) }), k(isGoogle(ai.slice(5)) ? "whereGoogle" : "readingHelp"));
      stage(f.text, lang, null); paper(f.text, lang, null);
      tools(); link();
    } else pick(f, first[0], first[1], quiet !== false);
    if (odd) { odd = false; notice(t("badLink")); }
  }
  /** program: true when the page itself chose the question, so nothing is scrolled. */
  function pick(f, item, b, program) {
    each($("questions").children, function (x) { x.setAttribute("aria-pressed", String(x === b)); });
    var ai = $("model").value, lang = $("lang").value;
    q = item.id;
    turn++; stopClock(); notice("");
    tools(); link();
    show.quiet = program === true && !pick.spoken;
    pick.spoken = true;
    if (isLive(ai)) ask({ text: f.text, question: item.text, lang: lang, send: lang, truth: item.truth }, ai.slice(5), aiName($("model").selectedOptions[0].textContent));
    else {
      var a = f.answers[ai][item.id];
      show({ text: f.text, question: item.text, answer: a, again: a.again, truth: item.truth, right: a.right, lang: lang, who: boot.models[ai],
        note: function () { return t("noteSaved", { ai: boot.models[ai], date: tested() }); } });
    }
    if (program !== true) toSlip();
  }
  /** On a phone the answer is below the questions: bring it up, once the new content has its size. */
  function toSlip() {
    if (narrow.matches) requestAnimationFrame(function () { $("slip").scrollIntoView({ block: "start", behavior: calm.matches ? "auto" : "smooth" }); });
  }
  function tested() {
    var d = new Date(boot.tested);
    return ui === "hi" && !isNaN(d) ? d.toLocaleDateString("hi-IN", { day: "numeric", month: "long", year: "numeric" }) : boot.tested;
  }
  function rows() { return Array.prototype.slice.call($("questions").querySelectorAll("button")); }
  function at() { return rows().findIndex(function (b) { return b.getAttribute("aria-pressed") === "true"; }); }
  function tools() {
    var i = at(), n = rows().length;
    each(document.querySelectorAll(".tools"), function (x) { x.hidden = own || !n; });
    $("where").textContent = i < 0 ? "" : t("whereQ", { n: i + 1, all: n });
    $("prev").disabled = i <= 0; $("next").disabled = i >= n - 1;
    $("mistake").hidden = !(boot.mistakes || []).length;
    $("share").hidden = isLive($("model").value || "");
  }
  $("prev").addEventListener("click", function () { var b = rows()[at() - 1]; if (b) b.click(); });
  $("next").addEventListener("click", function () { var b = rows()[at() + 1]; if (b) b.click(); });
  // Up and Down move through the questions. With a live AI they only move the focus: asking takes minutes, so it needs Enter.
  $("questions").addEventListener("keydown", function (e) {
    var list = rows(), i = list.indexOf(document.activeElement);
    if (i < 0 || e.altKey || e.ctrlKey || e.metaKey) return;
    var to = e.key === "ArrowDown" ? i + 1 : e.key === "ArrowUp" ? i - 1 : e.key === "Home" ? 0 : e.key === "End" ? list.length - 1 : -1;
    if (to < 0 || to >= list.length) return;
    e.preventDefault();
    list[to].focus();
    if (!isLive($("model").value)) list[to].click();
  });
  /** Steps through every wrong answer that the checker stopped, in all documents. */
  $("mistake").addEventListener("click", function () {
    var list = boot.mistakes, here = [$("doc").value, $("lang").value, $("model").value, String(q)].join("|");
    var i = list.findIndex(function (m) { return m.join("|") === here; });
    if (i < 0) i = (mistakeAt == null ? -1 : mistakeAt);
    mistakeAt = (i + 1) % list.length;
    var m = list[mistakeAt];
    $("doc").value = m[0]; $("lang").value = m[1]; wantedModel = m[2];
    refresh(m[3], false);
  });
  var mistakeAt = null, odd = false;

  // ---------------------------------------------------------------- the address bar
  function address() {
    var p = new URLSearchParams();
    if (own) p.set("mode", "own");
    else if (q != null) {
      p.set("doc", $("doc").value); p.set("lang", $("lang").value);
      if (!isLive($("model").value)) p.set("model", $("model").value);
      p.set("q", q);
    }
    if (ui === "hi") p.set("ui", "hi");
    var s = p.toString();
    return location.pathname + (s ? "?" + s : "");
  }
  var linking = null;
  /** A held-down arrow key would hit the browser's limit on address changes, so only the last one is written. */
  function link() {
    clearTimeout(linking);
    linking = setTimeout(function () { try { history.replaceState(null, "", address() + location.hash); } catch (e) { /* only the address is out of date */ } }, 120);
  }
  $("share").addEventListener("click", function () {
    var p = $("share-text");
    copyText(location.origin + address(), function (ok) {
      p.textContent = t(ok ? "copied" : "copyFailed");
      announce(p.textContent);
      clearTimeout(p.back);
      p.back = setTimeout(function () { p.textContent = t("share"); }, 2200);
    });
  });
  function notice(text) {
    var old = document.querySelector(".notice");
    if (old) old.remove();
    if (text) $("slip").parentNode.insertBefore(el("p", "notice", text), $("slip"));
  }

  // ================================================================ a live AI (only with run.bat ui)
  var timer = null, waiting = null;
  function isGoogle(id) { return id === "gemini"; }
  function stopClock() {
    if (timer) clearInterval(timer);
    timer = null;
    if (waiting) waiting.abort();
    waiting = null;
    $("own-ask").disabled = false;
  }
  /** The program answers in English. The ones a reader is likely to meet are translated here. */
  var BUSY = "The AI is still working on the last question. Try again in a moment.";
  var SERVER_HI = {
    "Add a document and a question first.": "पहले दस्तावेज़ और सवाल डालें।",
    "This document is too long. Try up to about 80 pages.": "यह दस्तावेज़ बहुत लंबा है। लगभग 80 पन्नों तक ही चलेगा।",
    "The AI is still working on the last question. Try again in a moment.": "AI अभी पिछले सवाल पर काम कर रहा है। थोड़ी देर में फिर कोशिश करें।",
    "That AI is not available any more. Reload the page.": "वह AI अब नहीं मिल रहा। पेज फिर से खोलें।",
    "This document is too long for this AI, so it may not have read all of it.": "यह दस्तावेज़ इस AI के लिए बहुत लंबा है, इसलिए हो सकता है उसने पूरा न पढ़ा हो।",
    "This AI has had too many questions. Wait a minute and try again.": "इस AI से बहुत सवाल पूछे जा चुके हैं। एक मिनट रुककर फिर कोशिश करें।",
    "This AI refused to answer.": "इस AI ने जवाब देने से मना कर दिया।",
    "The program was restarted. Reload this page.": "प्रोग्राम फिर से शुरू हुआ है। यह पेज फिर से खोलें।"
  };
  function serverHindi(s) {
    var pages = /^This document is too long for this AI\. Try up to about (\d+) pages\.$/.exec(s);
    return pages ? "यह दस्तावेज़ इस AI के लिए बहुत लंबा है। लगभग " + pages[1] + " पन्नों तक आज़माइए।" : SERVER_HI[s];
  }
  function ask(x, ai, name) {
    var moved = document.activeElement === $("own-ask") || holdsFocus();   // that button is about to be switched off
    stopClock();
    x.open = x.live = true;
    var help = isGoogle(ai) ? "readingCloud" : "readingHelp", mine = ++turn, began = Date.now(), abort = window.AbortController ? new AbortController() : null;
    shown = null; play++; timers.forEach(clearTimeout); timers = [];
    waiting = abort;
    $("own-ask").disabled = true;
    $("result").hidden = true;
    stage(x.text, x.lang, null); paper(x.text, x.lang, null);
    message.now = null;
    function draw() {
      var held = moved || holdsFocus(), box = clear($("slip")), words = el("div");
      moved = false;
      box.className = "slip note asking";
      add(box, add(words, el("p", "answer", t("reading", { ai: name })), el("p", "why", t(help))),
        el("p", "clock", ""), button("", t("cancel"), function () {
          turn++; stopClock();
          message(k("cancelled"), k("cancelledHelp"));
          announce(t("cancelled"));
          if (own) $("own-ask").focus({ preventScroll: true });
        }), el("div", "progress"));
      if (held) toFocus();
      tick();
    }
    function tick() {
      var c = $("slip").querySelector(".clock"), s = Math.floor((Date.now() - began) / 1000);
      if (c) c.textContent = Math.floor(s / 60) + ":" + ("0" + s % 60).slice(-2);
    }
    ask.draw = draw;
    draw();
    announce(t("reading", { ai: name }) + ". " + t(help));
    timer = setInterval(tick, 1000);
    var body = new URLSearchParams({ token: token, ai: ai, lang: x.send || "", question: x.question, text: x.text });
    function send() {
      return fetch("/api/ask", { method: "POST", body: body, signal: abort ? abort.signal : undefined }).then(function (r) {
        return r.json().catch(function () { return { broke: true }; });
      }).then(function (r) {
        // The program answers one question at a time. If it is still on one that the reader gave up on, wait for it.
        if (r.error !== BUSY || mine !== turn || Date.now() - began > 180000) return r;
        if (help !== "queued") { help = "queued"; draw(); }
        return new Promise(function (go) { setTimeout(go, 2000); }).then(function () { return mine === turn ? send() : r; });
      });
    }
    send().then(function (r) {
      if (mine !== turn) return;
      waiting = null; stopClock();
      if (r.broke) return message(k("broke"), k("brokeHelp"), "bad");
      if (r.error) return message(function () { return ui === "hi" && serverHindi(r.error) || r.error; }, null, "bad");
      x.answer = { answer: r.answer, quote: r.quote }; x.again = r.again; x.who = r.model;
      x.note = function () { return t("noteLive", { ai: r.model, s: Math.max(1, Math.round(r.ms / 1000)) }); };
      show(x);
    }).catch(function () {
      if (mine !== turn) return;
      waiting = null; stopClock();
      message(k("lost"), k("lostHelp"), "bad");
    });
  }
  function askable() {
    var any = live.length > 0, sel = clear($("own-model"));
    live.forEach(function (a) { option(sel, a.id, a.name); });
    $("own-live").hidden = !any;
    $("own-setup").hidden = any || !token;
    $("own-public").hidden = !!token;
    privacy();
  }
  function findAis() {
    return fetch("/api/ais").then(function (r) { return r.json(); }).catch(function () { return []; }).then(function (list) {
      live = Array.isArray(list) ? list : [];
      askable();
      $("own-paste").open = !live.length;
    });
  }
  function privacy() {
    $("own-where").textContent = t(!live.length ? "whereLocal" : isGoogle($("own-model").value) ? "whereGoogle" : "whereHere");
  }
  $("own-model").addEventListener("change", privacy);
  $("own-again").addEventListener("click", function () {
    var note = $("own-looked");
    note.textContent = t("looking");
    findAis().then(function () {
      note.textContent = live.length ? "" : t("lookedNone");
      if (live.length) { if (!own && current) models(current); $("own-ask").focus(); }
    });
  });

  // ================================================================ your own document
  var sample = null;
  function fail(id, text, field) {
    var p = $("err-" + id);
    p.hidden = !text; p.textContent = text || "";
    if (field) {
      if (text) { field.setAttribute("aria-invalid", "true"); field.focus(); announce(text); } else field.removeAttribute("aria-invalid");
    }
  }
  function clearErrors() { fail("doc", "", $("own-doc")); fail("q", "", $("own-q")); fail("reply", "", $("own-reply")); }
  function ownLang(text) {
    if (sample && SAMPLES[sample].text === text) return sample;
    var letters = (text.match(/\p{L}/gu) || []).length, hindi = (text.match(/[\u0900-\u097F]/g) || []).length;
    return hindi * 3 > letters ? "hi" : "";
  }
  function ownInput() {
    var text = $("own-doc").value.trim(), question = $("own-q").value.trim();
    clearErrors();
    if (!text) { fail("doc", t("needDoc"), $("own-doc")); return null; }
    if (text.length > MAX_CHARS) { fail("doc", t("tooLong"), $("own-doc")); return null; }
    if (!question) { fail("q", t("needQ"), $("own-q")); return null; }
    var lang = ownLang(text);
    return { text: text, question: question, lang: lang, send: lang };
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
        if (j && (typeof j.answer === "object" && j.answer || typeof j.quote === "object" && j.quote)) return null;   // not a plain answer
        if (j && j.answer != null) return { answer: String(j.answer), quote: j.quote == null ? "" : String(j.quote) };
      } catch (e) { /* try the plain form */ }
    }
    var a = /(?:^|\n)[\s*"]*answer[\s*"]*[:=]\s*(.+)/i.exec(s), b = /(?:^|\n)[\s*"]*(?:quote|proof)[\s*"]*[:=]\s*(.+)/i.exec(s);
    function tidy(m) { return m ? m[1].replace(/^[\s*"\u201c]+|[\s*"\u201d,]+$/g, "") : ""; }
    return a ? { answer: tidy(a), quote: tidy(b) } : isNotFound(s) ? { answer: "NOT_FOUND", quote: "" } : null;
  }
  function ownEmpty() { message(k("ownEmpty"), k("ownEmptyHelp")); }
  /** Lays the typed document on the desk, without an answer. */
  function ownPaper() {
    var text = $("own-doc").value.trim();
    if (text.length > MAX_CHARS) text = "";
    whole = false;
    ownEmpty();
    stage(text, ownLang(text), null); paper(text, ownLang(text), null);
  }
  /** After an input error the last verdict goes away: it would look like the verdict on the new input. */
  function forget() { if (shown) ownPaper(); }
  function ideas() {
    var box = clear($("own-ideas")), s = sample && SAMPLES[sample];
    box.hidden = !s; $("own-sample").hidden = !s;
    if (s) s.ideas.forEach(function (i) {
      add(box, add(button("", null, function () {
        $("own-q").value = i[0]; $("own-reply").value = ""; practice();
        clearErrors();
      }), say("span", "", i[0], sample)));
    });
    practice();
  }
  function practiceReply() {
    var s = sample && SAMPLES[sample];
    return s && s.ideas.filter(function (i) { return i[0] === $("own-q").value.trim(); })[0];
  }
  function practice() { $("own-practice").hidden = !practiceReply(); $("practice-note").hidden = true; }
  $("own-practice").addEventListener("click", function () {
    var i = practiceReply();
    if (!i) return;
    $("own-reply").value = JSON.stringify([{ id: 1, answer: i[1], quote: i[2] }], null, 1);
    $("practice-note").hidden = false;
    fail("reply", "", $("own-reply"));
    $("own-check").focus({ preventScroll: true });
  });
  var typing = null;
  function docChanged() {
    clearTimeout(typing);
    turn++; stopClock();
    if (sample && $("own-doc").value.trim() !== SAMPLES[sample].text) { sample = null; ideas(); }
    fail("doc", "", $("own-doc"));
    typing = setTimeout(function () { if (own) ownPaper(); }, 350);
  }
  $("own-doc").addEventListener("input", docChanged);
  $("own-q").addEventListener("input", function () { fail("q", "", $("own-q")); practice(); });
  $("own-reply").addEventListener("input", function () { fail("reply", "", $("own-reply")); $("practice-note").hidden = true; });
  each(document.querySelectorAll("[data-sample]"), function (b) {
    b.addEventListener("click", function () {
      sample = b.getAttribute("data-sample");
      $("own-doc").value = SAMPLES[sample].text;
      $("own-q").value = SAMPLES[sample].ideas[0][0];
      $("own-reply").value = "";
      turn++; stopClock(); clearTimeout(typing);
      clearErrors(); ideas(); ownPaper();
    });
  });
  function readFile(f) {
    if (!f) return;
    if (f.size > MAX_CHARS * 4) return fail("doc", t("tooLong"), $("own-doc"));
    var r = new FileReader();
    r.onerror = function () { fail("doc", t("readFail"), $("own-doc")); };
    r.onload = function () {
      var s = String(r.result);
      if (/\u0000/.test(s) || (s.match(/\uFFFD/g) || []).length > s.length / 200 || /^%PDF|^PK\u0003/.test(s)) return fail("doc", t("notText"), $("own-doc"));
      if (!s.trim()) return fail("doc", t("emptyFile"), $("own-doc"));
      if (s.trim().length > MAX_CHARS) return fail("doc", t("tooLong"), $("own-doc"));
      $("own-doc").value = s;   // read back from the box later, so line endings are always the same
      docChanged();
    };
    r.readAsText(f);
  }
  $("own-open").addEventListener("click", function () { $("own-file").click(); });
  $("own-file").addEventListener("change", function () { readFile(this.files[0]); this.value = ""; });
  $("own-doc").addEventListener("dragover", function (e) { if (e.dataTransfer.types.indexOf("Files") >= 0) e.preventDefault(); });
  $("own-doc").addEventListener("drop", function (e) { if (e.dataTransfer.files.length) { e.preventDefault(); readFile(e.dataTransfer.files[0]); } });

  $("copy").addEventListener("click", function () {
    var x = ownInput();
    $("copied").textContent = "";
    if (x) copyText(promptFor(x), function (ok) { $("copied").textContent = t(ok ? "promptCopied" : "copyFailed"); });
  });
  $("own-check").addEventListener("click", function () {
    var x = ownInput(), raw = $("own-reply").value;
    if (!x) return forget();
    clearTimeout(typing);
    if (!raw.trim()) { forget(); return fail("reply", t("needReply"), $("own-reply")); }
    var a = readReply(raw);
    if (!a) forget();
    if (!a) return fail("reply", t("badReply"), $("own-reply"));
    turn++; stopClock();
    x.open = x.pasted = true;
    x.answer = a; x.practice = !$("practice-note").hidden;
    if (x.practice) x.note = function () { return t("practiceNote"); };
    x.who = null;
    show(x);
    toSlip();
  });
  $("own-ask").addEventListener("click", function () {
    var x = ownInput();
    if (!x) return forget();
    clearTimeout(typing);
    ask(x, $("own-model").value, aiName($("own-model").selectedOptions[0].textContent));
    toSlip();
  });
  $("own-q").addEventListener("keydown", function (e) { if (e.key === "Enter" && live.length && !$("own-ask").disabled) $("own-ask").click(); });

  // ================================================================ start
  function mode(toOwn, quiet) {
    own = toOwn; turn++; stopClock(); notice("");
    $("tab-test").setAttribute("aria-pressed", String(!own));
    $("tab-own").setAttribute("aria-pressed", String(own));
    $("setup-test").hidden = own; $("setup-own").hidden = !own;
    document.querySelector(".sub").hidden = own;   // the form needs the room
    tools(); link();
    if (own) ownPaper();
    else if (boot.docs.length) refresh(q == null ? undefined : q, quiet);
    else nothing();
  }
  function nothing() { message(k("noData"), k("noDataHelp")); stage("", "", null); $("page").hidden = true; }
  $("tab-test").addEventListener("click", function () { if (own) mode(false); });
  $("tab-own").addEventListener("click", function () { if (!own) mode(true); });
  $("doc").addEventListener("change", function () { refresh(); });
  $("lang").addEventListener("change", function () { refresh(q == null ? undefined : q); });
  $("model").addEventListener("change", function () {
    turn++; stopClock();
    if (current) questions(current, q == null ? undefined : q);
  });

  /** Everything on the page that is written in the reader's language. */
  function words() {
    var main = $("main");
    main.lang = ui;
    each(document.querySelectorAll("[data-t]"), function (e) {
      var key = e.getAttribute("data-t");
      if (EN[key] == null) EN[key] = e.textContent;
      e.textContent = t(key);
    });
    [["data-t-label", "aria-label"], ["data-t-ph", "placeholder"]].forEach(function (p) {
      each(document.querySelectorAll("[" + p[0] + "]"), function (e) {
        var key = e.getAttribute(p[0]);
        if (EN[key] == null) EN[key] = e.getAttribute(p[1]);
        e.setAttribute(p[1], t(key));
      });
    });
    $("ui-lang").textContent = ui === "hi" ? "English" : "हिंदी";
    $("ui-lang").lang = ui === "hi" ? "en" : "hi";
    each($("doc").options, function (o) { o.textContent = docName(o.value); });
    each($("lang").options, function (o) { o.textContent = t("lang_" + o.value) || o.value; });
    var g = $("model").querySelectorAll("optgroup");
    if (g[0]) g[0].label = t("savedGroup");
    if (g[1]) g[1].label = t("liveGroup");
    each($("questions").querySelectorAll("i"), function (i) { i.lastChild.textContent = t("st_" + i.className); });
    privacy();
  }
  function docName(id) {
    var d = boot.docs.filter(function (x) { return x.id === id; })[0], m = d && /^(Lease|Research report) (\d+) \(\D*(\d+) pages?\)$/.exec(d.name);
    if (!m) return d ? d.name : id;
    return t(m[1] === "Lease" ? "Lease" : "Report") + " " + m[2] + " (" + t(m[3] === "1" ? "pagesOne" : "pagesMany", { n: m[3] }) + ")";
  }
  $("ui-lang").addEventListener("click", function () {
    ui = ui === "hi" ? "en" : "hi";
    try { localStorage.setItem("btl-ui", ui); } catch (e) { /* the address keeps it */ }
    var note = document.querySelector(".notice");
    if (note) note.remove();
    clearErrors(); $("copied").textContent = ""; $("own-looked").textContent = "";
    words(); link(); tools();
    if (timer && ask.draw) ask.draw();
    else if (message.now) message.apply(null, message.now);
    else if (shown) { show.quiet = true; show(shown.x, true); show.quiet = false; }
    if (!shown && standing) { stage(standing.text, standing.lang, null); paper(standing.text, standing.lang, null); }
    pageLabel(pageNow);
  });

  each(document.querySelectorAll("[data-icon]"), function (e) { e.appendChild(icon(e.getAttribute("data-icon"))); });
  var at0 = new URLSearchParams(location.search), kept = null;
  try { kept = localStorage.getItem("btl-ui"); } catch (e) { /* private window */ }
  ui = (at0.get("ui") || kept) === "hi" ? "hi" : "en";

  boot.docs.forEach(function (d) { option($("doc"), d.id, d.name); });
  if (boot.docs.length) boot.docs[0].langs.forEach(function (l) { option($("lang"), l, l); });
  words();
  var start = boot.start || {}, first = start.question;
  if (start.doc) { $("doc").value = start.doc; $("lang").value = start.lang; wantedModel = start.model; }
  if (at0.get("doc") || at0.get("q")) {
    if (has($("doc"), at0.get("doc"))) {
      $("doc").value = at0.get("doc");
      if (has($("lang"), at0.get("lang"))) $("lang").value = at0.get("lang"); else if (at0.get("lang")) odd = true;
      wantedModel = at0.get("model"); first = at0.get("q") || undefined;
    } else odd = true;
  }
  askable();
  function begin() {
    if (at0.get("mode") === "own") { q = first; mode(true); } else if (boot.docs.length) refresh(first); else { tools(); nothing(); }
    // The 3D part waits until the page has been painted and is idle (in a background tab: until it is looked at).
    var idle = window.requestIdleCallback || function (fn) { return setTimeout(fn, 200); };
    requestAnimationFrame(function () { idle(startScene, { timeout: 1200 }); });
  }
  if (token) findAis().then(begin); else begin();
})();
