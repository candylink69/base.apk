(function () {
  if (window.__shellSave || !window.AndroidAPI) return;
  var blobs = new Map();
  var create = URL.createObjectURL.bind(URL);
  var revoke = URL.revokeObjectURL.bind(URL);
  URL.createObjectURL = function (obj) {
    var url = create(obj);
    if (obj instanceof Blob) blobs.set(url, obj);
    return url;
  };
  URL.revokeObjectURL = function (url) {
    revoke(url);
    setTimeout(function () { blobs.delete(url); }, 5000);
  };

  function read(blob) {
    return new Promise(function (resolve, reject) {
      var reader = new FileReader();
      reader.onload = function () { resolve(reader.result); };
      reader.onerror = reject;
      reader.readAsDataURL(blob);
    });
  }

  async function save(href, name) {
    try {
      var blob = blobs.get(href) || await (await fetch(href)).blob();
      var type = blob.type || 'application/octet-stream';
      var id = Date.now() + '-' + Math.random();
      AndroidAPI.downloadStart(id);
      for (var i = 0; i < blob.size; i += 524288) {
        var data = await read(blob.slice(i, i + 524288));
        AndroidAPI.downloadChunk(id, data.slice(data.indexOf(',') + 1));
      }
      var ext = (type.split('/')[1] || 'bin').split(/[+;]/)[0];
      AndroidAPI.downloadEnd(id, name || 'file_' + Date.now() + '.' + ext, type);
    } catch (e) {
      AndroidAPI.toast('Save failed: ' + e.message);
    }
  }
  window.__shellSave = save;

  function handle(a) {
    if (!a || !a.hasAttribute('download')) return false;
    var href = a.href;
    var local = location.hostname === 'appassets.androidplatform.net' && href.indexOf(location.origin + '/') === 0;
    if (!/^(blob|data):/.test(href) && !local) return false;
    save(href, a.getAttribute('download') || (local ? decodeURIComponent(href.split(/[?#]/)[0].split('/').pop()) : ''));
    return true;
  }

  document.addEventListener('click', function (e) {
    var a = e.target.closest && e.target.closest('a[download]');
    if (a && !e.defaultPrevented && handle(a)) e.preventDefault();
  });
  var click = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function () {
    if (!handle(this)) click.call(this);
  };

  window.print = function () { AndroidAPI.printPage(); };

  if (!navigator.share) {
    navigator.share = function (d) {
      d = d || {};
      if (d.files) return Promise.reject(new TypeError('File sharing is not supported'));
      AndroidAPI.shareText([d.title, d.text, d.url].filter(Boolean).join('\n'));
      return Promise.resolve();
    };
  }
})();
