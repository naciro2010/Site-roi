/* ==========================================================================
   R.O.I. · RUN ON INVESTMENT · la préinscription
   Le formulaire du haut de l'accueil. Il parle à POST /api/preinscription
   (le backend, dossier backend/), garde la réponse dans ce navigateur pour ne pas redemander
   deux fois la même chose, et tend le lien vers l'app.

   Ce que ce navigateur retient (localStorage, clé roi.pre) : la référence,
   le jeton d'onboarding et les champs saisis. /inscription/ s'en sert pour
   pré-remplir le dossier (assets/compte.js).

   Sans serveur (aperçu statique), la préinscription reste dans le navigateur
   et un bandeau le dit, comme pour le compte.
   ========================================================================== */
(function () {
  'use strict';

  var d = document, body = d.body;
  var CLE = 'roi.pre', CLE_LOCAL = 'roi.local.pre';
  var racine = body.getAttribute('data-racine') || './';
  try { if (localStorage.getItem('roi.sso') === '1') { d.documentElement.classList.add('sso'); } } catch (e) { /* privé */ }
  var APP = (body.getAttribute('data-app') || 'https://roi-mvp.up.railway.app').replace(/\/+$/, '');
  var DISTANCES = { '5': '5 km', '10': '10 km' };
  // L'état du dossier → l'étape en cours (1 à 5), ce qui est acquis, ce qui suit.
  var STATUTS = {
    preinscrit: [2, 'Préinscription enregistrée.', 'Prochaine étape : constituer votre dossier.'],
    demande: [2, 'Dossier reçu.', 'Prochaine étape : transmettre votre justificatif depuis votre espace.'],
    justificatif: [3, 'Justificatif reçu.', 'Votre dossier est en cours de validation ; la réponse vous parvient sous 48 heures ouvrées.'],
    valide: [4, 'Dossier validé.', 'Le lien de règlement vous est adressé par e-mail.'],
    paye: [5, 'Dossard confirmé.', 'Rendez-vous sur la ligne de départ.']
  };

  function $(s, r) { return (r || d).querySelector(s); }
  function $$(s, r) { return [].slice.call((r || d).querySelectorAll(s)); }
  function pose(nom, valeur) { $$('[data-t="' + nom + '"]').forEach(function (el) { el.textContent = valeur == null ? '' : valeur; }); }
  function lit(cle) { try { return JSON.parse(localStorage.getItem(cle)); } catch (e) { return null; } }
  function ecrit(cle, v) { try { if (v == null) { localStorage.removeItem(cle); } else { localStorage.setItem(cle, JSON.stringify(v)); } } catch (e) { /* navigation privée */ } }

  var bloc = $('#preinscription'), form = $('#f-preinscription'), fait = $('#pre-ok'), rappel = $('.cta-fixe');
  if (!bloc || !form || !fait) { return; }

  // Le code d'invitation d'un membre, s'il est dans l'adresse.
  var invitation = (new URLSearchParams(location.search).get('invitation') || '').toUpperCase().replace(/[^A-Z0-9]/g, '').slice(0, 20);

  /* ---- L'état « déjà préinscrit » ---- */
  function affiche(pre, focus) {
    var oui = !!(pre && pre.reference);
    form.hidden = oui; fait.hidden = !oui;
    if (rappel) { rappel.hidden = oui; }
    if (!oui) { return; }
    pose('pre.prenom', pre.prenom ? ', ' + pre.prenom : '');
    pose('pre.reference', pre.reference);
    pose('pre.distance', DISTANCES[pre.distance] || '');
    pose('pre.vague', pre.vague ? pre.vague.prix + ' € · vague ' + pre.vague.nom : '');
    // Où en est l'admission : l'étape en cours, et ce qui est attendu ensuite.
    var s = STATUTS[pre.etat] || STATUTS.preinscrit;
    $$('.pre-statut li', fait).forEach(function (li, i) {
      li.classList.toggle('fait', i < s[0] - 1);
      if (i === s[0] - 1) { li.setAttribute('aria-current', 'step'); } else { li.removeAttribute('aria-current'); }
    });
    pose('pre.statut', s[1]); pose('pre.suite', s[2]); pose('pre.copie', '');
    // L'app relit le dossard avec la référence et l'e-mail (GET /api/dossier) ;
    // le jeton lui ouvre le profil complet pour son onboarding (GET /api/onboarding).
    var app = $('#pre-app');
    if (app) {
      app.href = APP + '/?dossier=' + encodeURIComponent(pre.reference) + '&email=' + encodeURIComponent(pre.email || '') +
        (pre.jeton ? '&jeton=' + encodeURIComponent(pre.jeton) : '');
    }
    var dossier = $('#pre-dossier');
    if (dossier) {
      dossier.href = racine + (pre.compte ? 'espace/' : 'inscription/' + (pre.jeton ? '?pre=' + encodeURIComponent(pre.jeton) : ''));
      dossier.firstElementChild.textContent = pre.compte ? 'Accéder à mon espace' : 'Constituer mon dossier';
    }
    if (focus) { fait.focus({ preventScroll: true }); bloc.scrollIntoView({ block: 'nearest' }); }
  }

  /* ---- Le serveur, ou le navigateur s'il n'y en a pas ---- */
  var modeLocal = false;
  /* Une note au-dessus du formulaire, créée seulement quand elle a quelque chose
     à dire : rien de technique ne traîne dans la page servie. */
  function note(classe, titre, texte) {
    if ($('.' + classe, form)) { return; }
    var p = d.createElement('p'), b = d.createElement('b');
    p.className = classe + ' encart';
    b.className = 'cap-s c-terre'; b.textContent = titre + ' ';
    p.appendChild(b); p.appendChild(d.createTextNode(texte));
    form.insertBefore(p, $('.form-msg', form));
  }
  function noteLocal() {
    if (modeLocal) { note('note-local', 'Aperçu hors ligne.', 'Cette préinscription n\'est conservée que dans ce navigateur.'); }
  }
  function appel(methode, chemin, corps) {
    return fetch(racine + chemin, {
      method: methode,
      headers: corps ? { 'Content-Type': 'application/json' } : {},
      body: corps ? JSON.stringify(corps) : undefined,
      credentials: 'same-origin'
    }).then(function (r) {
      // Pas de serveur derrière (hébergement statique) : la réponse est du HTML.
      if ((r.headers.get('content-type') || '').indexOf('application/json') < 0) { throw { statique: true }; }
      return r.json().then(function (j) { j._status = r.status; return j; });
    }).catch(function (e) {
      if (e && e.statique || e instanceof TypeError) { modeLocal = true; return local(methode, chemin, corps || {}); }
      throw e;
    });
  }
  /* Les règles de saisie, les mêmes que celles du serveur (Echanges.kt). */
  function verifie(c) {
    var e = {};
    if (!String(c.prenom || '').trim()) { e.prenom = 'Veuillez indiquer votre prénom.'; }
    if (!String(c.nom || '').trim()) { e.nom = 'Veuillez indiquer votre nom.'; }
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(String(c.email || '').trim())) { e.email = 'Veuillez saisir une adresse e-mail valide.'; }
    if (!String(c.fonction || '').trim()) { e.fonction = 'Veuillez indiquer votre fonction, telle qu\'elle figurera sur le dossard.'; }
    if (!String(c.entreprise || '').trim()) { e.entreprise = 'Veuillez indiquer votre entreprise, ou votre nom si vous exercez en nom propre.'; }
    if (!c.consent) { e.consent = 'Votre accord est nécessaire pour poursuivre.'; }
    return e;
  }
  function saisie() {
    var c = {};
    new FormData(form).forEach(function (v, k) { c[k] = v; });
    c.consent = form.elements.consent.checked;
    return c;
  }

  /* ---- Le pas à pas : trois groupes courts, un seul à l'écran ---- */
  var groupes = $$('.pre-groupe', form), reperes = $$('.pre-etapes li', form);
  var retour = $('.pre-retour', form), libelle = $('[data-libelle]', form), pas = 1;
  function groupeDe(champ) {
    var el = champ && champ.length && !champ.tagName ? champ[0] : champ;
    return el && el.closest ? groupes.indexOf(el.closest('.pre-groupe')) + 1 : 0;
  }
  function va(n, focus) {
    pas = Math.max(1, Math.min(groupes.length, n));
    groupes.forEach(function (g, i) { g.classList.toggle('actif', i === pas - 1); });
    reperes.forEach(function (li, i) {
      li.classList.toggle('fait', i < pas - 1);
      if (i === pas - 1) { li.setAttribute('aria-current', 'step'); } else { li.removeAttribute('aria-current'); }
    });
    if (retour) { retour.hidden = pas === 1; }
    if (libelle) { libelle.textContent = pas < groupes.length ? 'Continuer' : 'Réserver mon dossard'; }
    if (focus) {
      var cible = $('[aria-invalid=true]', groupes[pas - 1]) || $('input,select', groupes[pas - 1]);
      if (cible) { cible.focus({ preventScroll: true }); }
    }
  }
  // Les erreurs du groupe affiché, avant de passer au suivant.
  function controle() {
    var toutes = verifie(saisie()), ici = {};
    Object.keys(toutes).forEach(function (k) { if (groupeDe(form.elements[k]) === pas) { ici[k] = toutes[k]; } });
    if (!Object.keys(ici).length) { erreurs({}); return true; }
    erreurs({ erreur: 'Certains champs appellent une correction.', champs: ici });
    return false;
  }
  if (retour) { retour.addEventListener('click', function () { erreurs({}); va(pas - 1, true); }); }

  function local(methode, chemin, c) {
    var rep = function (status, corps) { corps._status = status; return Promise.resolve(corps); };
    var vague = window.roiVague ? window.roiVague() : { code: 'regulier', nom: 'Régulier', prix: 400 };
    if (chemin === 'api/sante') { return rep(200, { ok: true, vague: vague }); }
    if (chemin.indexOf('api/invitation') === 0 || chemin.indexOf('api/onboarding') === 0) { return rep(404, { erreur: 'Aperçu sans serveur.' }); }
    var email = String(c.email || '').trim().toLowerCase(), erreurs = verifie(c);
    if (Object.keys(erreurs).length) { return rep(422, { erreur: 'Certains champs appellent une correction.', champs: erreurs }); }
    var l = lit(CLE_LOCAL) || [];
    if (l.indexOf(email) >= 0) { return rep(409, { erreur: 'Cette adresse est déjà préinscrite.', champs: { email: 'Adresse déjà préinscrite : votre tarif est garanti.' } }); }
    l.push(email); ecrit(CLE_LOCAL, l);
    return rep(201, {
      jeton: '',
      preinscription: {
        reference: 'E01-L' + String(l.length).padStart(5, '0'), email: email, prenom: String(c.prenom).trim(), nom: String(c.nom).trim(),
        fonction: String(c.fonction).trim(), entreprise: String(c.entreprise).trim(), profil: c.profil || 'autre',
        objectif: c.objectif || 'pairs', distance: String(c.distance || '10'), vague: vague, etat: 'preinscrit', compte: false
      }
    });
  }

  /* ---- L'entreprise : les propositions de l'annuaire public ----
     On tape un nom ou un SIREN, le site propose (GET api/entreprises, qui
     interroge l'annuaire de l'État). En choisir une pose le nom exact et garde
     son SIREN. Rien n'oblige à choisir : le champ se remplit aussi à la main,
     et sans réponse de l'annuaire il reste un champ ordinaire. */
  (function () {
    var champ = form.elements.entreprise, siren = form.elements.siren;
    var liste = $('#pre-entreprise-liste'), aide = $('#pre-entreprise-aide');
    if (!champ || !siren || !liste || !window.fetch) { return; }
    var trouvees = [], actif = -1, minuteur = null, tour = 0;
    champ.setAttribute('role', 'combobox');
    champ.setAttribute('aria-autocomplete', 'list');
    champ.setAttribute('aria-controls', liste.id);
    champ.setAttribute('aria-expanded', 'false');

    function ferme() {
      liste.hidden = true; liste.textContent = ''; trouvees = []; actif = -1;
      champ.setAttribute('aria-expanded', 'false'); champ.removeAttribute('aria-activedescendant');
    }
    function marque(i) {
      actif = i;
      $$('li', liste).forEach(function (li, n) { li.setAttribute('aria-selected', n === i ? 'true' : 'false'); });
      if (i >= 0) { champ.setAttribute('aria-activedescendant', 'pre-entreprise-' + i); } else { champ.removeAttribute('aria-activedescendant'); }
    }
    function choisit(e) {
      champ.value = e.nom.slice(0, 80); siren.value = e.siren;
      ferme();
      if (aide) { aide.textContent = 'SIREN ' + e.siren.replace(/(\d{3})(?=\d)/g, '$1 ') + (e.ville ? ' · ' + e.ville : '') + '. Il accélérera la validation de votre dossier.'; }
    }
    function montre(l) {
      ferme(); trouvees = l;
      l.forEach(function (e, i) {
        var li = d.createElement('li'), nom = d.createElement('b'), lieu = d.createElement('span');
        li.id = 'pre-entreprise-' + i; li.setAttribute('role', 'option'); li.setAttribute('aria-selected', 'false');
        nom.textContent = e.nom;
        lieu.textContent = [e.cp, e.ville].filter(Boolean).join(' ') + ' · SIREN ' + e.siren;
        li.appendChild(nom); li.appendChild(lieu);
        // mousedown : avant que le champ ne perde le focus.
        li.addEventListener('mousedown', function (ev) { ev.preventDefault(); choisit(e); });
        liste.appendChild(li);
      });
      liste.hidden = !l.length;
      champ.setAttribute('aria-expanded', l.length ? 'true' : 'false');
    }
    function cherche() {
      var q = champ.value.trim(), moi = ++tour;
      if (q.length < 3) { ferme(); return; }
      fetch(racine + 'api/entreprises?q=' + encodeURIComponent(q), { headers: { Accept: 'application/json' } })
        .then(function (r) { return r.ok && (r.headers.get('content-type') || '').indexOf('application/json') >= 0 ? r.json() : { entreprises: [] }; })
        // Une réponse arrivée après une frappe plus récente ne s'affiche pas.
        .then(function (j) { if (moi === tour && d.activeElement === champ) { montre(j.entreprises || []); } })
        .catch(function () { /* sans annuaire, le champ reste un champ */ });
    }
    champ.addEventListener('input', function () {
      // Le nom a changé : le SIREN choisi ne vaut plus.
      siren.value = ''; if (aide) { aide.textContent = ''; }
      clearTimeout(minuteur); minuteur = setTimeout(cherche, 300);
    });
    champ.addEventListener('keydown', function (ev) {
      if (liste.hidden) { return; }
      if (ev.key === 'ArrowDown') { ev.preventDefault(); marque((actif + 1) % trouvees.length); }
      else if (ev.key === 'ArrowUp') { ev.preventDefault(); marque(actif <= 0 ? trouvees.length - 1 : actif - 1); }
      else if (ev.key === 'Enter' && actif >= 0) { ev.preventDefault(); ev.stopPropagation(); choisit(trouvees[actif]); }
      else if (ev.key === 'Escape') { ev.preventDefault(); ferme(); }
    });
    champ.addEventListener('blur', function () { tour++; clearTimeout(minuteur); ferme(); });
  })();

  /* ---- Les erreurs, champ par champ ---- */
  function erreurs(rep) {
    $$('[aria-invalid]', form).forEach(function (e) { e.removeAttribute('aria-invalid'); });
    $$('.champ-err', form).forEach(function (e) { e.textContent = ''; });
    var consent = $('.consent', form), premier = null;
    consent.classList.remove('err');
    Object.keys(rep.champs || {}).forEach(function (k) {
      var champ = form.elements[k], m = $('[data-t="e.' + k + '"]', form);
      if (m) { m.textContent = rep.champs[k]; }
      if (k === 'consent') { consent.classList.add('err'); premier = premier || champ; return; }
      if (champ && champ.setAttribute) { champ.setAttribute('aria-invalid', 'true'); premier = premier || champ; }
    });
    // Un code d'invitation refusé n'a pas de champ à lui : il se lit en tête du formulaire.
    var msg = $('.form-msg', form);
    msg.textContent = (rep.champs && rep.champs.invitation) || rep.erreur || '';
    // Adresse déjà connue : la suite est proposée, plutôt qu'une impasse.
    if (rep._status === 409) {
      var suite = d.createElement('a');
      suite.href = racine + (rep.compte ? 'connexion/' : 'inscription/');
      suite.textContent = rep.compte ? 'Accéder à mon espace' : 'Constituer mon dossier';
      suite.className = 'ml-2';
      msg.appendChild(suite);
    }
    // Le lecteur d'écran annonce l'erreur du champ qui reçoit le focus (aria-describedby).
    if (premier && groupeDe(premier) && groupeDe(premier) !== pas) { va(groupeDe(premier)); }
    if (premier && premier.focus) { premier.focus(); }
  }
  function corrige(e) {
    var t = e.target, m = t.name ? $('[data-t="e.' + t.name + '"]', form) : null;
    if (!t.name) { return; }
    if (t.removeAttribute) { t.removeAttribute('aria-invalid'); }
    if (m) { m.textContent = ''; }
    if (t.name === 'consent') { $('.consent', form).classList.remove('err'); }
    if (!$('[aria-invalid]', form) && !$('.consent.err', form)) { $('.form-msg', form).textContent = ''; }
  }
  form.addEventListener('input', corrige);
  form.addEventListener('change', corrige);

  /* ---- L'envoi ---- */
  form.addEventListener('submit', function (e) {
    e.preventDefault();
    // « Continuer » (ou Entrée) : le groupe affiché est vérifié, puis le suivant s'ouvre.
    if (!controle()) { return; }
    if (pas < groupes.length) { va(pas + 1, true); return; }
    var bouton = $('button[type=submit]', form), corps = saisie();
    // D'où vient la préinscription, quand le lien le dit (?utm_source=linkedin).
    corps.source = (new URLSearchParams(location.search).get('utm_source') || '').slice(0, 80);
    if (invitation) { corps.invitation = invitation; }
    bouton.disabled = true; bouton.setAttribute('aria-busy', 'true');
    appel('POST', 'api/preinscription', corps).then(function (rep) {
      bouton.disabled = false; bouton.setAttribute('aria-busy', 'false');
      noteLocal();
      if (rep._status >= 400) { erreurs(rep); return; }
      var pre = rep.preinscription;
      pre.jeton = rep.jeton || '';
      // Le SIREN choisi dans l'annuaire : il pré-remplira le dossier.
      pre.siren = corps.siren || '';
      ecrit(CLE, pre);
      affiche(pre, true);
    }).catch(function () {
      bouton.disabled = false; bouton.setAttribute('aria-busy', 'false');
      erreurs({ erreur: 'Le service est momentanément indisponible. Veuillez réessayer dans un instant, ou nous écrire à contact@runoninvestment.com.' });
    });
  });

  /* Le lien d'accès à l'application, à garder : il identifie la personne sans mot de passe. */
  $$('[data-action="preCopier"]').forEach(function (b) {
    b.addEventListener('click', function () {
      var lien = ($('#pre-app') || {}).href || '';
      var dit = function (m) { pose('pre.copie', m); };
      if (navigator.clipboard && lien) { navigator.clipboard.writeText(lien).then(function () { dit('Lien copié.'); }, function () { dit(lien); }); }
      else { dit(lien); }
    });
  });

  /* « Ce n'est pas moi » : ce navigateur oublie la préinscription (elle reste enregistrée). */
  $$('[data-action="preOublier"]').forEach(function (b) {
    b.addEventListener('click', function () { ecrit(CLE, null); form.reset(); erreurs({}); va(1); affiche(null); form.elements.prenom.focus(); });
  });

  /* ---- Tout ce qui mène au formulaire ---- */
  // Une carte de distance (ou ?distance=10 dans l'adresse) coche la distance au passage.
  function distance(v) {
    $$('input[name=distance]', form).forEach(function (r) { if (r.value === v) { r.checked = true; } });
  }
  distance(new URLSearchParams(location.search).get('distance') || '');
  d.addEventListener('click', function (e) {
    var a = e.target.closest ? e.target.closest('a[href$="#preinscription"]') : null;
    if (!a) { return; }
    if (a.getAttribute('data-distance')) { distance(a.getAttribute('data-distance')); }
    // Le bloc s'allume un instant, et le premier champ prend le focus sans faire sauter la page.
    bloc.classList.remove('eclat'); void bloc.offsetWidth; bloc.classList.add('eclat');
    if (!form.hidden) { setTimeout(function () { va(pas, true); }, 450); }
  });

  // Le rappel du bas d'écran n'apparaît que lorsque le formulaire n'est plus visible.
  if (rappel && 'IntersectionObserver' in window) {
    new IntersectionObserver(function (ens) {
      rappel.classList.toggle('visible', !ens[0].isIntersecting);
    }, { threshold: 0 }).observe(bloc);
  }

  va(1);
  var connu = lit(CLE);
  affiche(connu);
  if (connu && connu.jeton) {
    appel('GET', 'api/onboarding?jeton=' + encodeURIComponent(connu.jeton)).then(function (rep) {
      if (!rep.onboarding) { return; }
      rep.onboarding.jeton = connu.jeton;
      ecrit(CLE, rep.onboarding);
      affiche(rep.onboarding);
    }).catch(function () { /* le dernier statut connu reste affiché */ });
  }
  // Venu par le lien d'un membre (?invitation=CODE) : on dit qui invite, et le code part avec le formulaire.
  if (invitation) {
    appel('GET', 'api/invitation?code=' + encodeURIComponent(invitation)).then(function (rep) {
      if (!rep.invitation) { return; }
      note('note-invite', 'Sur invitation.', rep.invitation.parrain.prenom + ' ' + rep.invitation.parrain.nom +
        ' vous parraine : aucun autre justificatif ne vous sera demandé.');
    }).catch(function () { /* le code sera vérifié à l'envoi */ });
  }
  // Retour d'une connexion unique sans dossier à cette adresse : la préinscription d'abord.
  if (new URLSearchParams(location.search).get('sso') === 'sans-dossier') {
    note('note-sso', 'Accès créé.', 'Aucune préinscription ne correspond encore à cette adresse. Préinscrivez-vous avec la même adresse e-mail : votre dossier s\'ouvrira ensuite.');
  }
  // Le tarif garanti est celui de la vague du jour, tel que le serveur le calcule.
  appel('GET', 'api/sante').then(function (rep) {
    noteLocal();
    if (rep.vague) { pose('pre.tarif', rep.vague.prix + ' €'); }
    // Connexion unique : les éléments data-sso="avec" / "hors" suivent (voir compte.js).
    d.documentElement.classList.toggle('sso', !!rep.sso);
    try { if (rep.sso) { localStorage.setItem('roi.sso', '1'); } else { localStorage.removeItem('roi.sso'); } } catch (e) { /* privé */ }
  }).catch(function () { /* le texte de la page reste */ });
})();
