(function (DARK, MEMBER, CSS) {
  // Habillage du forum dans l'appli Potes'n'Roll : classes sur <html>, feuille de style,
  // et ouverture des images dans la visionneuse. Idempotent (peut être exécuté deux fois).
  if (window.__pnrApp) return;
  window.__pnrApp = 1;

  function apply() {
    var d = document.documentElement;
    if (!d) return false;
    d.classList.add('pnr-app');
    if (DARK) d.classList.add('pnr-dark');
    d.classList.add(MEMBER ? 'pnr-member' : 'pnr-guest');
    if (!document.getElementById('pnr-style')) {
      var s = document.createElement('style');
      s.id = 'pnr-style';
      s.textContent = CSS;
      (document.head || d).appendChild(s);
    }
    return true;
  }
  if (!apply()) {
    var mo = new MutationObserver(function () { if (apply()) mo.disconnect(); });
    mo.observe(document, { childList: true, subtree: true });
  }

  // Une fois la page lue : membre connecté ou invité (corrige la supposition de départ)
  function ready() {
    var d = document.documentElement;
    if (!d || !document.getElementById('footer')) return;
    var member = !!document.getElementById('profile_menu_top');
    d.classList.toggle('pnr-member', member);
    d.classList.toggle('pnr-guest', !member);
    // Page de connexion : le bouton « Connexion » du haut fait doublon, et on choisit
    // d'office la durée de connexion la plus longue pour que les notifications continuent.
    var login = document.querySelector('form#frmLogin, form[action*="action=login2"]');
    if (login) {
      d.classList.add('pnr-login');
      var sel = login.querySelector('select[name="cookielength"]');
      if (sel && !sel.dataset.pnr) {
        var best = -1, max = -1;
        for (var i = 0; i < sel.options.length; i++) {
          var v = parseInt(sel.options[i].value, 10) || 0;
          if (v > max) { max = v; best = i; }
        }
        if (best >= 0) sel.selectedIndex = best;
        sel.dataset.pnr = '1';
      }
    }
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', ready);
  else ready();

  // ---------- Brouillons : ce qu'on tape est gardé sur le téléphone jusqu'à l'envoi ----------
  function draftKey() {
    var s = location.search || '', m;
    if (/action=post/.test(s) && /[;&?]msg=\d+/.test(s)) return null; // modification d'un message existant
    if ((m = s.match(/topic=(\d+)/))) return 'topic:' + m[1];
    if (/action=pm/.test(s)) {
      m = s.match(/[;&?](?:u|pmsg)=(\d+)/);
      return 'pm:' + (m ? m[1] : 'new');
    }
    if (/action=post/.test(s) && (m = s.match(/board=(\d+)/))) return 'board:' + m[1];
    return null;
  }
  function editorOf(ta) {
    try { if (window.sceditor && sceditor.instance) return sceditor.instance(ta) || null; } catch (e) {}
    return null;
  }
  function getText(ta) {
    var ed = editorOf(ta);
    try { return String(ed ? ed.val() : ta.value); } catch (e) { return String(ta.value); }
  }
  function setText(ta, t) {
    var ed = editorOf(ta);
    try { if (ed) ed.val(t); } catch (e) {}
    ta.value = t;
  }
  var draftsStarted = false;
  function drafts() {
    if (draftsStarted) return;
    var ta = document.querySelector('textarea[name="message"]');
    var name = draftKey();
    if (!ta || !ta.form || !name) return;
    var store;
    try { store = window.localStorage; store.getItem('pnr'); } catch (e) { return; }
    draftsStarted = true;
    var key = 'pnr-draft:' + name;
    var saved = null;
    try { saved = JSON.parse(store.getItem(key) || 'null'); } catch (e) {}
    if (saved && (typeof saved.v !== 'string' || Date.now() - saved.t > (saved.sent ? 864e5 : 30 * 864e5))) saved = null;
    // Le texte gardé apparaît déjà dans les messages de la page : il a bien été publié
    if (saved) {
      var probe = saved.v.replace(/\[[^\]]*\]/g, ' ').replace(/\s+/g, ' ').trim().slice(0, 40);
      var posts = document.getElementById('forumposts');
      if (probe.length >= 8 && posts && posts.innerText.replace(/\s+/g, ' ').indexOf(probe) >= 0) saved = null;
    }
    if (!saved) { try { store.removeItem(key); } catch (e) {} }

    function notice(text, action, run) {
      var box = document.createElement('div');
      box.className = 'noticebox pnr-draft';
      box.appendChild(document.createTextNode(text + ' '));
      var a = document.createElement('a');
      a.href = '#';
      a.textContent = action;
      a.addEventListener('click', function (e) { e.preventDefault(); run(); box.remove(); });
      box.appendChild(a);
      ta.parentNode.insertBefore(box, ta);
    }
    var current = getText(ta);
    if (saved && saved.v.trim() && saved.v !== current) {
      if (!current.trim() && !saved.sent) {
        setText(ta, saved.v);
        notice('Brouillon restauré.', 'Effacer', function () {
          setText(ta, '');
          last = '';
          try { store.removeItem(key); } catch (e) {}
        });
      } else {
        notice(saved.sent ? 'Ton dernier message ici a été gardé au cas où.' : 'Tu as un brouillon pour ce message.',
          'Le reprendre', function () { setText(ta, saved.v); });
      }
    }
    var last = getText(ta);
    function save(sent) {
      var v = getText(ta);
      if (!sent && v === last) return;
      last = v;
      try {
        if (v.trim()) store.setItem(key, JSON.stringify({ v: v, t: Date.now(), sent: !!sent }));
        else store.removeItem(key);
      } catch (e) {}
    }
    setInterval(function () { save(false); }, 3000);
    document.addEventListener('visibilitychange', function () { if (document.hidden) save(false); });
    window.addEventListener('pagehide', function () { save(false); });
    ta.form.addEventListener('submit', function () { save(true); });
  }
  // L'éditeur de SMF se met en place après le chargement : on attend un peu
  function startDrafts() { setTimeout(drafts, 500); }
  if (document.readyState === 'complete') startDrafts();
  else window.addEventListener('load', startDrafts);

  // Toucher une image d'un message l'ouvre en grand dans l'appli
  document.addEventListener('click', function (e) {
    var el = e.target;
    if (!el || el.tagName !== 'IMG') return;
    if (el.closest('.sceditor-container, .poster, .signature, .smiley, #top_section, #header')) return;
    if (el.classList.contains('smiley') || el.classList.contains('avatar')) return;
    var a = el.closest('a');
    var src = null;
    if (a) {
      if (/action=dlattach/.test(a.href) && (/image/.test(a.href) || el.classList.contains('atc_img'))) {
        src = a.href.replace(/;thumb/, '');
      } else {
        return; // image qui sert de lien : on laisse le lien fonctionner
      }
    } else if (el.classList.contains('bbc_img') || el.classList.contains('atc_img')) {
      if ((el.naturalWidth || el.width) < 80) return;
      src = el.currentSrc || el.src;
    }
    if (!src || !/^https?:/.test(src)) return;
    e.preventDefault();
    e.stopPropagation();
    location.href = 'pnrapp://image?u=' + encodeURIComponent(src);
  }, true);
})
