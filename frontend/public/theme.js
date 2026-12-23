// Runs before first paint so a saved dark theme does not flash white.
(function () {
  var saved = null;
  try { saved = localStorage.getItem('cloudarc-theme'); } catch (e) { /* storage blocked */ }
  var dark = saved ? saved === 'dark' : matchMedia('(prefers-color-scheme: dark)').matches;
  document.documentElement.dataset.theme = dark ? 'dark' : 'light';
})();
