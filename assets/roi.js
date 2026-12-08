/* ==========================================================================
   R.O.I. · RUN ON INVESTMENT · le site
   La nav (menu, session, filet de progression, section courante), la vague
   tarifaire du jour, puis les deux démonstrations de l'accueil : la journée
   heure par heure et l'app. Aucune dépendance. Sans JavaScript, tout le
   contenu reste lisible : l'animation affiche son état final.
   ========================================================================== */
(function () {
  'use strict';

  var d = document, body = d.body;
  var racine = body.getAttribute('data-racine') || './';
  var page = body.getAttribute('data-page') || 'accueil';
  // L'app R.O.I. vit sur une autre origine : data-app sur <body> pour la changer (voir README).
  var APP = (body.getAttribute('data-app') || 'https://roi-mvp.up.railway.app').replace(/\/+$/, '');
  var reduit = !!(window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches);

  function $(s, r) { return (r || d).querySelector(s); }
  function $$(s, r) { return [].slice.call((r || d).querySelectorAll(s)); }
  function texte(el, t) { if (el && el.textContent !== t) { el.textContent = t; } }

  /* La vague tarifaire du jour, pour l'aperçu sans serveur (compte.js,
     preinscription.js). Mêmes dates que vagueCourante() du backend (Referentiel.kt) et que
     les cartes de index.html : à garder alignées. */
  window.roiVague = function () {
    var t = Date.now();
    if (t <= Date.parse('2026-11-30T23:59:59+01:00')) { return { code: 'early', nom: 'Early Bird', prix: 350 }; }
    if (t <= Date.parse('2027-01-31T23:59:59+01:00')) { return { code: 'regulier', nom: 'Régulier', prix: 400 }; }
    return { code: 'last', nom: 'Dernière vague', prix: 500 };
  };

  $$('a.lien-app').forEach(function (a) { a.href = APP + '/'; a.target = '_blank'; a.rel = 'noopener'; });

  /* ------------------------------------------------------------------ Nav -- */
  var nav = $('#nav');
  if (nav) {
    var burger = $('.nav-burger', nav), barre = $('.nav-progres', nav), compte = $('.nav-compte', nav);
    var liensSection = $$('a[data-section]', nav);

    // « Connexion » devient « Mon espace » dès qu'une session est ouverte (clé posée par compte.js).
    window.roiNavCompte = function () {
      var p = null;
      try { p = localStorage.getItem('roi.connecte'); } catch (e) { /* stockage indisponible */ }
      if (!compte) { return; }
      compte.textContent = p ? 'Mon espace' : 'Connexion';
      compte.setAttribute('href', racine + (p ? 'espace/' : 'connexion/'));
    };
    window.roiNavCompte();

    var ouvre = function (oui) {
      nav.classList.toggle('ouvert', oui);
      if (burger) { burger.setAttribute('aria-expanded', oui ? 'true' : 'false'); burger.textContent = oui ? 'Fermer' : 'Menu'; }
    };
    if (burger) { burger.addEventListener('click', function () { ouvre(!nav.classList.contains('ouvert')); }); }
    d.addEventListener('keydown', function (e) {
      if (e.key === 'Escape' && nav.classList.contains('ouvert')) { ouvre(false); if (burger) { burger.focus(); } }
    });
    d.addEventListener('click', function (e) {
      var a = e.target.closest ? e.target.closest('a[href]') : null;
      if (!a) { if (!nav.contains(e.target)) { ouvre(false); } return; }
      if (nav.contains(a)) { ouvre(false); }
      // Une ancre vers une question de la FAQ l'ouvre en arrivant.
      var h = a.getAttribute('href'), i = h.indexOf('#');
      var cible = i >= 0 && h.slice(i + 1) ? d.getElementById(h.slice(i + 1)) : null;
      if (cible && cible.tagName === 'DETAILS') { cible.open = true; }
    });
    if (location.hash) {
      var arrivee = d.getElementById(decodeURIComponent(location.hash.slice(1)));
      if (arrivee && arrivee.tagName === 'DETAILS') { arrivee.open = true; }
    }

    // Le filet sous la barre se remplit à mesure qu'on descend ; sur l'accueil,
    // le lien de la section à l'écran est souligné.
    var ANCRES = liensSection.map(function (a) { return a.getAttribute('data-section'); });
    var enAttente = false, courante = null;
    var mesure = function () {
      enAttente = false;
      var course = d.documentElement.scrollHeight - window.innerHeight;
      var part = course > 0 ? Math.min(Math.max(window.scrollY / course, 0), 1) : 0;
      if (barre) { barre.style.width = (part * 100).toFixed(2) + '%'; }
      if (page !== 'accueil') { return; }
      var seuil = nav.offsetHeight + 28, vue = null;
      ANCRES.forEach(function (id) {
        var el = d.getElementById(id);
        if (el && el.getBoundingClientRect().top <= seuil) { vue = id; }
      });
      if (vue !== courante) {
        courante = vue;
        liensSection.forEach(function (a) { a.classList.toggle('actif', a.getAttribute('data-section') === vue); });
      }
    };
    var planifie = function () { if (!enAttente) { enAttente = true; requestAnimationFrame(mesure); } };
    var calibre = function () { d.documentElement.style.setProperty('--nav-h', nav.offsetHeight + 'px'); };
    window.addEventListener('scroll', planifie, { passive: true });
    window.addEventListener('resize', function () {
      if (window.innerWidth >= 1120) { ouvre(false); }
      calibre(); planifie();
    });
    calibre(); mesure();
  }

  /* ------------------------------------- Accueil : la journée heure par heure -- */
  function deux(n) { return (n < 10 ? '0' : '') + n; }
  function hhmm(m) { m = Math.round(m); return deux(Math.floor(m / 60)) + ':' + deux(m % 60); }

  var elJ = $('#anim-journee');
  if (elJ) {
    // En minutes depuis minuit (600 = 10 h, le départ commun). À garder alignés avec les libellés des segments dans index.html.
    var J0 = 420, J1 = 1200;
    var SEGS = [
      { debut: 480, fin: 600, lieu: 'Grande Arche', legende: 'Ouverture du village au pied de la Grande Arche : retrait des dossards, consignes, échauffement et premières présentations.' },
      { debut: 600, fin: 625, lieu: 'Parcours', legende: 'Départ commun des 5 et 10 kilomètres. Chacun trouve son allure et ses voisins de foulée ; la conversation s\'engage dès les premiers hectomètres.' },
      { debut: 625, fin: 690, lieu: 'Arena de La Défense', legende: 'Arrivées dans l\'Arena, jusqu\'à 11 h 30. Les échanges nés sur le parcours se poursuivent sitôt la ligne franchie.' },
      { debut: 690, fin: 750, lieu: 'Arena de La Défense', legende: 'Café et récupération, en compagnie de celles et ceux qui ont couru à vos côtés.' },
      { debut: 750, fin: 840, lieu: 'Arena de La Défense', legende: 'Déjeuner servi sur place, propice aux présentations.' },
      { debut: 840, fin: 1020, lieu: 'Arena de La Défense', legende: 'Rendez-vous d\'affaires, confirmés par les deux parties, chacun à sa borne.' },
      { debut: 1035, fin: 1080, lieu: 'Arena de La Défense', legende: 'Prises de parole sur scène, confiées à des participants qui ont couru le matin.' },
      { debut: 1110, fin: 1200, lieu: 'Arena de La Défense', legende: 'Cocktail et soirée, ouverts à l\'ensemble des participants.' }
    ];
    // Avec prefers-reduced-motion, rien ne bouge seul : la lecture reste à la main.
    var j = { t: J1, lecture: !reduit, vu: false, deja: false, attente: 0, cur: -2 };

    var dessineJ = function () {
      var t = j.t, cur = -1;
      texte($('[data-jr="heure"]', elJ), hhmm(t));
      $$('[data-jr-seg]', elJ).forEach(function (el, k) {
        var s = SEGS[k];
        if (!s) { return; }
        if (t >= s.debut) { cur = k; }
        var p = t >= s.fin ? 100 : t >= s.debut ? (t - s.debut) / (s.fin - s.debut) * 100 : 0;
        if (el.firstElementChild) { el.firstElementChild.style.width = p.toFixed(1) + '%'; }
      });
      if (cur !== j.cur) {
        j.cur = cur;
        var s = SEGS[cur];
        texte($('[data-jr="legende"]', elJ), s ? s.legende : 'Avant l\'ouverture du village.');
        texte($('[data-jr="lieu"]', elJ), s ? s.lieu : 'Grande Arche');
        $$('[data-jr-chip]', elJ).forEach(function (el, k) { el.setAttribute('aria-pressed', k === cur ? 'true' : 'false'); });
      }
      texte($('[data-jr="play"]', elJ), j.lecture ? 'Pause' : 'Lecture');
    };

    $$('[data-seg]', elJ).forEach(function (b) {
      b.addEventListener('click', function () {
        var s = SEGS[+b.getAttribute('data-seg')];
        if (s) { j.t = s.debut + 0.01; j.attente = 0; j.cur = -2; dessineJ(); }
      });
    });
    var playJ = $('[data-action="jouerJ"]', elJ);
    if (playJ) {
      playJ.addEventListener('click', function () {
        j.lecture = !j.lecture; j.vu = true;
        if (j.lecture && j.t >= J1) { j.t = J0; j.attente = 0; }
        dessineJ();
      });
    }

    // L'animation ne tourne que lorsqu'elle est à l'écran, et repart du début
    // la première fois qu'on la voit.
    if ('IntersectionObserver' in window) {
      new IntersectionObserver(function (ens) {
        ens.forEach(function (en) {
          j.vu = en.isIntersecting;
          if (j.vu && !j.deja && j.lecture) { j.deja = true; j.t = J0; }
        });
      }, { threshold: 0.2 }).observe(elJ);
    } else { j.vu = true; }

    dessineJ();
    var dernier = 0, V = (J1 - J0) / 24000;
    var boucle = function (now) {
      var dt = dernier ? Math.min(100, now - dernier) : 0;
      dernier = now;
      if (j.lecture && j.vu) {
        if (j.t >= J1) { j.attente += dt; if (j.attente > 2500) { j.t = J0; j.attente = 0; dessineJ(); } }
        else { j.t = Math.min(J1, j.t + dt * V); dessineJ(); }
      }
      requestAnimationFrame(boucle);
    };
    requestAnimationFrame(boucle);
  }

  /* --------------------------------------------- Accueil : l'app en démo -- */
  var onglets = $$('[data-onglet]');
  if (onglets.length) {
    var e = { onglet: 0, propose: false, sortie: false, marc: null, ines: null };
    var TITRES = ['Ma course', 'Mes rendez-vous', 'Mes échanges'];
    var si = function (nom, oui) { $$('[data-if="' + nom + '"]').forEach(function (el) { el.hidden = !oui; }); };
    var bProp = $('[data-action="proposer"]'), bSortie = $('[data-action="venir"]');
    var rend = function () {
      onglets.forEach(function (b) {
        var on = +b.getAttribute('data-onglet') === e.onglet;
        b.setAttribute(b.getAttribute('role') === 'tab' ? 'aria-selected' : 'aria-pressed', on ? 'true' : 'false');
      });
      texte($('[data-t="telTitre"]'), TITRES[e.onglet]);
      si('p0', e.onglet === 0); si('p1', e.onglet === 1); si('p2', e.onglet === 2);
      if (bProp) { texte(bProp, e.propose ? 'Demande envoyée' : 'Proposer'); bProp.classList.toggle('fait', e.propose); bProp.disabled = e.propose; }
      if (bSortie) { texte(bSortie, e.sortie ? 'Inscrit ✓' : 'Je viens'); bSortie.setAttribute('aria-pressed', e.sortie ? 'true' : 'false'); }
      si('marcVisible', e.marc !== 'non'); si('marcAttente', e.marc === null); si('marcOk', e.marc === 'ok'); si('marcDecline', e.marc === 'non');
      si('inesAttente', e.ines === null); si('inesFait', e.ines !== null);
      texte($('[data-t="inesNote"]'), e.ines === 'ok'
        ? 'Demande acceptée. Vous pouvez écrire à Inès et lui proposer un créneau.'
        : 'Demande laissée sans réponse. Inès ne reçoit aucune alerte.');
    };
    var ACTIONS = {
      proposer: function () { e.propose = true; },
      venir: function () { e.sortie = !e.sortie; },
      marcOui: function () { e.marc = 'ok'; }, marcNon: function () { e.marc = 'non'; },
      inesOui: function () { e.ines = 'ok'; }, inesNon: function () { e.ines = 'non'; }
    };
    onglets.forEach(function (b) { b.addEventListener('click', function () { e.onglet = +b.getAttribute('data-onglet'); rend(); }); });
    Object.keys(ACTIONS).forEach(function (nom) {
      $$('[data-action="' + nom + '"]').forEach(function (b) { b.addEventListener('click', function () { ACTIONS[nom](); rend(); }); });
    });
    rend();
  }
})();
