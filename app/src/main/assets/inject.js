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
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', ready);
  else ready();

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
