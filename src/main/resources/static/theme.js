(function () {
  const storageKey = 'board.theme';
  const root = document.documentElement;

  function readTheme() {
    try {
      return window.localStorage.getItem(storageKey) === 'light' ? 'light' : 'dark';
    } catch {
      return 'dark';
    }
  }

  // Set the saved theme before the stylesheets load.
  root.dataset.theme = readTheme();

  window.setBoardTheme = function (theme) {
    if (theme !== 'light' && theme !== 'dark') return root.dataset.theme;

    root.dataset.theme = theme;
    try {
      window.localStorage.setItem(storageKey, theme);
    } catch {
      // Switching still works when browser storage is unavailable.
    }
    return theme;
  };
})();
