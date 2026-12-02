/* ==========================================================================
   R.O.I. · RUN ON INVEST · le site
   La nav (menu, session, filet de progression, section courante), puis les
   trois démonstrations de l'accueil : la journée heure par heure, le plan des
   départs, l'app. Aucune dépendance. Sans JavaScript, tout le contenu reste
   lisible : les animations affichent leur état final.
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

  /* ---------------------------------------------- Accueil : les animations -- */
  // Les minutes depuis minuit servent d'horloge commune aux deux frises.
  function deux(n) { return (n < 10 ? '0' : '') + n; }
  function hhmm(m) { m = Math.round(m); return deux(Math.floor(m / 60)) + ':' + deux(m % 60); }
  function lisible(m) { m = Math.round(m); return Math.floor(m / 60) + ' h' + (m % 60 ? ' ' + deux(m % 60) : ''); }

  var elJ = $('#anim-journee'), elD = $('#anim-departs');
  if (elJ || elD) {
    var J0 = 420, J1 = 1200, D0 = 510, D1 = 705;
    // À garder alignés avec les libellés des segments et des sas dans index.html.
    var SEGS = [
      { debut: 450, fin: 525, lieu: 'Grande Arche', legende: 'Village au pied de la Grande Arche : retrait des dossards, consigne, échauffement.' },
      { debut: 525, fin: 660, lieu: 'Parcours', legende: 'Les sas partent l\'un après l\'autre, du semi-marathon au 5 km. Chacun court à son allure.' },
      { debut: 660, fin: 690, lieu: 'Plénitude Arena', legende: 'Toutes les distances arrivent dans l\'Arena dans la même demi-heure. Ton dossard te sert de badge.' },
      { debut: 690, fin: 750, lieu: 'Plénitude Arena', legende: 'Café des finishers, tables par sas : premières conversations avec ceux qui ont couru à ton allure.' },
      { debut: 750, fin: 840, lieu: 'Plénitude Arena', legende: 'Déjeuner par secteur d\'activité. Le placement est préparé à partir des profils.' },
      { debut: 840, fin: 1020, lieu: 'Plénitude Arena', legende: 'Rendez-vous acceptés des deux côtés, aux bornes des cinq quartiers et aux stands d\'hôtes.' },
      { debut: 1035, fin: 1080, lieu: 'Plénitude Arena', legende: 'Trois fondateurs qui ont couru le matin prennent la parole, sans support projeté.' },
      { debut: 1110, fin: 1200, lieu: 'Plénitude Arena', legende: 'Soirée ouverte à tous. Dîner des fondateurs pour les formules Premium et Cercle.' }
    ];
    var SAS = [
      { dep: 525, a1: 660, a2: 685, km: 21.1 }, { dep: 550, a1: 660, a2: 685, km: 21.1 }, { dep: 575, a1: 660, a2: 685, km: 21.1 },
      { dep: 595, a1: 660, a2: 680, km: 10 }, { dep: 615, a1: 660, a2: 680, km: 10 }, { dep: 625, a1: 660, a2: 670, km: 10 },
      { dep: 630, a1: 660, a2: 680, km: 5 }, { dep: 645, a1: 665, a2: 675, km: 5 }
    ];
    var LEGENDES = [
      [510, '8 h 30 : le village est ouvert. Le semi-marathon partira en premier.'],
      [525, '8 h 45 : premier départ. Le semi part en premier, les allures les plus lentes d\'abord.'],
      [575, '9 h 35 : dernier sas du semi. Plus l\'allure est rapide, plus le départ est tardif.'],
      [595, '9 h 55 : départs du 10 km, pendant que le semi est à mi-parcours.'],
      [630, '10 h 30 : départs du 5 km. Toutes les courses convergent vers l\'Arena.'],
      [660, '11 h : premières arrivées, toutes distances confondues.'],
      [685, '11 h 25 : tous les sas sont arrivés. L\'après-midi commence en même temps pour tout le monde.']
    ];
    // Avec prefers-reduced-motion, rien ne bouge seul : la lecture reste à la main.
    var j = { t: J1, lecture: !reduit, vu: false, deja: false, attente: 0, cur: -2 };
    var dp = { t: D1, lecture: !reduit, vu: false, deja: false, attente: 0 };

    var dessineJ = function () {
      if (!elJ) { return; }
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

    var dessineD = function () {
      if (!elD) { return; }
      var t = dp.t, plage = D1 - D0, enCourse = 0, arrives = 0;
      texte($('[data-dp="heure"]', elD), hhmm(t));
      $$('[data-dp-row]', elD).forEach(function (el, k) {
        var l = SAS[k];
        if (!l) { return; }
        var fin = (l.a1 + l.a2) / 2, run = 0, txt;
        if (t < l.dep) { txt = 'Départ ' + lisible(l.dep); }
        else if (t < fin) { run = t - l.dep; enCourse++; txt = 'Km ' + (l.km * run / (fin - l.dep)).toFixed(1).replace('.', ','); }
        else { run = fin - l.dep; arrives++; txt = '✓ Arrivé'; }
        var b = $('[data-dp-barre]', el);
        if (b) { b.style.width = (run / plage * 100).toFixed(2) + '%'; }
        texte($('[data-dp-etat]', el), txt);
      });
      texte($('[data-dp="course"]', elD), String(enCourse));
      texte($('[data-dp="arrives"]', elD), String(arrives));
      var leg = LEGENDES[0][1];
      LEGENDES.forEach(function (x) { if (t >= x[0]) { leg = x[1]; } });
      texte($('[data-dp="legende"]', elD), leg);
      var c = $('[data-dp="curseur"]', elD);
      if (c) { c.value = Math.round(t); c.setAttribute('aria-valuetext', lisible(t)); }
      texte($('[data-dp="play"]', elD), dp.lecture ? 'Pause' : 'Lecture');
    };

    var avance = function (a, t0, t1, v, pause, dt) {
      if (!a.lecture || !a.vu) { return false; }
      if (a.t >= t1) { a.attente += dt; if (a.attente > pause) { a.t = t0; a.attente = 0; return true; } return false; }
      a.t = Math.min(t1, a.t + dt * v);
      return true;
    };
    var bascule = function (a, t0, t1, dessine) {
      a.lecture = !a.lecture; a.vu = true;
      if (a.lecture && a.t >= t1) { a.t = t0; a.attente = 0; }
      dessine();
    };

    if (elJ) {
      $$('[data-seg]', elJ).forEach(function (b) {
        b.addEventListener('click', function () {
          var s = SEGS[+b.getAttribute('data-seg')];
          if (s) { j.t = s.debut + 0.01; j.attente = 0; j.cur = -2; dessineJ(); }
        });
      });
      var playJ = $('[data-action="jouerJ"]', elJ);
      if (playJ) { playJ.addEventListener('click', function () { bascule(j, J0, J1, dessineJ); }); }
    }
    if (elD) {
      var playD = $('[data-action="jouerD"]', elD);
      if (playD) { playD.addEventListener('click', function () { bascule(dp, D0, D1, dessineD); }); }
      var curseur = $('[data-dp="curseur"]', elD);
      if (curseur) { curseur.addEventListener('input', function () { dp.lecture = false; dp.t = +curseur.value; dessineD(); }); }
    }

    // Les animations ne tournent que lorsqu'elles sont à l'écran, et repartent
    // du début la première fois qu'on les voit.
    if ('IntersectionObserver' in window) {
      var io = new IntersectionObserver(function (ens) {
        ens.forEach(function (en) {
          var a = en.target === elJ ? j : dp;
          a.vu = en.isIntersecting;
          if (a.vu && !a.deja && a.lecture) { a.deja = true; a.t = a === j ? J0 : D0; }
        });
      }, { threshold: 0.2 });
      [elJ, elD].forEach(function (el) { if (el) { io.observe(el); } });
    } else { j.vu = dp.vu = true; }

    dessineJ(); dessineD();
    var dernier = 0;
    var boucle = function (now) {
      var dt = dernier ? Math.min(100, now - dernier) : 0;
      dernier = now;
      if (avance(j, J0, J1, (J1 - J0) / 24000, 2500, dt)) { dessineJ(); }
      if (avance(dp, D0, D1, (D1 - D0) / 18000, 3000, dt)) { dessineD(); }
      requestAnimationFrame(boucle);
    };
    requestAnimationFrame(boucle);
  }

  /* --------------------------------------------- Accueil : l'app en démo -- */
  var onglets = $$('[data-onglet]');
  if (onglets.length) {
    var e = { onglet: 0, propose: false, sortie: false, marc: null, ines: null };
    var TITRES = ['Mes courses', 'Mes rendez-vous', 'Mes rencontres'];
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
        ? 'Demande acceptée. Le contact est ouvert : tu peux écrire à Inès et lui proposer un créneau.'
        : 'Demande laissée à expirer. Inès ne reçoit aucune notification : elle ne saura pas si tu l\'as vue.');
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
