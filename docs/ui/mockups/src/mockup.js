(function () {
  var params = new URLSearchParams(location.search);
  var concept = (params.get('concept') || 'a').toLowerCase();
  if (['a', 'b', 'c', 'd'].indexOf(concept) < 0) concept = 'a';
  document.body.dataset.concept = concept;

  // The neon direction is dark-first: show its app screen in the dark theme.
  if (concept === 'd') {
    var app = document.querySelector('.screen.app');
    if (app) {
      app.classList.remove('theme-light');
      app.classList.add('theme-dark');
    }
  }

  if (params.has('shot')) {
    var shot = params.get('shot');
    document.body.classList.add('shot');
    document.querySelectorAll('.phone-slot').forEach(function (slot) {
      slot.classList.toggle('active', slot.dataset.screen === shot);
    });
  }
})();
