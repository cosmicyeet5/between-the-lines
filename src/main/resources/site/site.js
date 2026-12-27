// "You be the editor": pick Print or Hold on each answer, then see the truth.
// Without JavaScript the truth is simply visible.
(function () {
  "use strict";
  var cards = Array.prototype.slice.call(document.querySelectorAll(".galley"));
  if (!cards.length) return;
  document.documentElement.classList.add("js");
  var right = 0, done = 0;
  var tally = document.querySelector(".tally");
  cards.forEach(function (card) {
    var buttons = Array.prototype.slice.call(card.querySelectorAll("button"));
    var decided = false;
    var reveal = card.querySelector(".reveal");
    reveal.setAttribute("role", "status");
    buttons.forEach(function (b) {
      b.setAttribute("aria-pressed", "false");
      b.addEventListener("click", function () {
        if (decided) return;
        decided = true;
        b.setAttribute("aria-pressed", "true");
        buttons.forEach(function (x) { if (x !== b) x.disabled = true; });
        reveal.classList.add("on");
        done++;
        if (b.dataset.choice === card.dataset.print) right++;
        if (done === cards.length && tally) {
          tally.textContent = "You called " + right + " of " + cards.length + " correctly.";
        }
      });
    });
  });
})();
