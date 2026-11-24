(function (global) {
  'use strict';

  var messages = null;
  var loading = null;

  function get(section, key, fallback) {
    var group = messages && messages[section];
    var text = group && group[key];
    return text == null || text === '' ? (fallback == null ? key : fallback) : text;
  }

  function apply(root) {
    var scope = root || document;
    scope.querySelectorAll('[data-i18n]').forEach(function (el) {
      el.textContent = get(el.getAttribute('data-i18n').split('.')[0],
        el.getAttribute('data-i18n').split('.').slice(1).join('.'),
        el.textContent);
    });
    scope.querySelectorAll('[data-i18n-title]').forEach(function (el) {
      var path = el.getAttribute('data-i18n-title').split('.');
      el.setAttribute('title', get(path[0], path.slice(1).join('.'), el.getAttribute('title') || ''));
    });
    var title = scope.querySelector('html[data-i18n-document-title]');
    if (title) {
      var parts = title.getAttribute('data-i18n-document-title').split('.');
      document.title = get(parts[0], parts.slice(1).join('.'), document.title);
    }
  }

  function load() {
    if (loading) return loading;
    loading = fetch('/ui-messages.json', {cache: 'no-store'})
      .then(function (res) { return res.ok ? res.json() : {}; })
      .then(function (data) {
        messages = data || {};
        apply(document);
        return messages;
      })
      .catch(function () {
        messages = {};
        return messages;
      });
    return loading;
  }

  global.UiMessages = {get: get, load: load, apply: apply};
})(window);
