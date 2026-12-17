/* ==========================================================================
   R.O.I. · RUN ON INVESTMENT · le compte
   Inscription, connexion, espace. Parle à /api/… (le backend, dossier backend/).
   Si le site est servi sans serveur (aperçu statique), on bascule sur un
   mode local : les comptes vivent dans le navigateur, et on le dit.
   Messages au vouvoiement, identiques à ceux du backend.
   ========================================================================== */
(function () {
  'use strict';

  var CLE_LOCAL = 'roi.local.comptes';
  var CLE_SESSION_LOCALE = 'roi.local.session';
  var CLE_NAV = 'roi.connecte'; // lu par roi.js pour basculer « Connexion » → « Mon espace »
  // L'app R.O.I vit sur une autre origine : data-app sur <body> pour la changer (voir README).
  var APP = (document.body.getAttribute('data-app') || 'https://roi-mvp.up.railway.app').replace(/\/+$/, '');

  /* Les listes partagées avec le backend (Referentiel.kt) : à garder alignées. */
  var OBJECTIFS = { vendre: 'Développer ma clientèle', financer: 'Lever des fonds', associer: 'Trouver un associé', recruter: 'Recruter des talents', pairs: 'Échanger entre pairs' };
  /* Deux distances, un seul départ : il n'y a plus de sas. */
  var DISTANCES = ['5', '10'];
  var distanceOk = function (v) { return DISTANCES.indexOf(String(v)) >= 0 ? String(v) : '10'; };

  /* La connexion unique (Keycloak) : le serveur dit si elle est active
     (/api/sante). La réponse est gardée, pour que la page suivante s'affiche
     d'emblée dans le bon mode. Les éléments data-sso="avec" / "hors" suivent. */
  var CLE_SSO = 'roi.sso';
  var sso = false;
  function modeSso(oui) {
    sso = !!oui;
    document.documentElement.classList.toggle('sso', sso);
    try { if (sso) { localStorage.setItem(CLE_SSO, '1'); } else { localStorage.removeItem(CLE_SSO); } } catch (e) { /* privé */ }
  }
  try { if (localStorage.getItem(CLE_SSO) === '1') { sso = true; document.documentElement.classList.add('sso'); } } catch (e) { /* privé */ }
  var SSO_MESSAGES = {
    interrompu: 'La connexion n\'a pas abouti. Veuillez réessayer.',
    indisponible: 'Le service de connexion est momentanément indisponible. Veuillez réessayer dans un instant.',
    email: 'Votre adresse e-mail doit être confirmée : ouvrez le lien reçu par e-mail, puis reconnectez-vous.'
  };

  /* ---------------------------------------------------------------- API ---- */
  var api = {
    modeLocal: false,
    appel: function (methode, chemin, corps) {
      return fetch(chemin, {
        method: methode,
        headers: corps ? { 'Content-Type': 'application/json' } : {},
        body: corps ? JSON.stringify(corps) : undefined,
        credentials: 'same-origin'
      }).then(function (r) {
        var ct = r.headers.get('content-type') || '';
        // Pas de serveur derrière (hébergement statique) : 404/405 en HTML.
        if (ct.indexOf('application/json') < 0) { throw { statique: true, status: r.status }; }
        return r.json().then(function (j) { j._status = r.status; return j; });
      }).catch(function (e) {
        if (e && e.statique || e instanceof TypeError) { api.modeLocal = true; return local.appel(methode, chemin, corps); }
        throw e;
      });
    }
  };

  /* -------------------------------------------- Mode local (sans serveur) ---- */
  var local = {
    lit: function () { try { return JSON.parse(localStorage.getItem(CLE_LOCAL)) || []; } catch (e) { return []; } },
    ecrit: function (l) { try { localStorage.setItem(CLE_LOCAL, JSON.stringify(l)); } catch (e) { /* privé */ } },
    hache: function (mdp) {
      // Un hachage sommaire — ce mode ne sert qu'à l'aperçu, jamais en production.
      var h = 5381; for (var i = 0; i < mdp.length; i++) { h = ((h << 5) + h + mdp.charCodeAt(i)) | 0; }
      return 'l:' + (h >>> 0).toString(16);
    },
    vague: function () { return window.roiVague(); }, // défini par roi.js, chargé avant
    publie: function (c) { var o = {}; for (var k in c) { if (k !== 'mdp') { o[k] = c[k]; } } return o; },
    courant: function () {
      var id; try { id = localStorage.getItem(CLE_SESSION_LOCALE); } catch (e) { id = null; }
      if (!id) { return null; }
      return local.lit().filter(function (c) { return c.id === id; })[0] || null;
    },
    appel: function (methode, chemin, d) {
      d = d || {};
      var l = local.lit();
      var rep = function (status, corps) { corps._status = status; corps._local = true; return Promise.resolve(corps); };
      if (methode === 'POST' && chemin === '/api/inscription') {
        var email = String(d.email || '').trim().toLowerCase();
        var erreurs = verifieInscription(d);
        if (Object.keys(erreurs).length) { return rep(422, { erreur: 'Certains champs appellent une correction.', champs: erreurs }); }
        if (l.some(function (c) { return c.email === email; })) { return rep(409, { erreur: 'Un compte existe déjà avec cette adresse.', champs: { email: 'Adresse déjà utilisée. Veuillez vous connecter.' } }); }
        var now = new Date().toISOString();
        var c = {
          id: 'l-' + Date.now().toString(36), reference: 'E01-L' + String(l.length + 1).padStart(5, '0'),
          email: email, mdp: local.hache(String(d.mdp)), prenom: String(d.prenom).trim(), nom: String(d.nom).trim(),
          fonction: String(d.fonction).trim(), entreprise: String(d.entreprise).trim(), profil: d.profil || 'autre', voie: d.voie || 'kbis',
          siren: d.siren || '', objectif: OBJECTIFS[d.objectif] ? d.objectif : 'pairs',
          distance: distanceOk(d.distance), formule: d.formule || 'dossard',
          vague: local.vague(), etat: 'demande', cree: now, maj: now
        };
        l.push(c); local.ecrit(l);
        try { localStorage.setItem(CLE_SESSION_LOCALE, c.id); } catch (e) { /* privé */ }
        return rep(201, { compte: local.publie(c) });
      }
      if (methode === 'POST' && chemin === '/api/connexion') {
        var em = String(d.email || '').trim().toLowerCase();
        var trouve = l.filter(function (c) { return c.email === em; })[0];
        if (!trouve || trouve.mdp !== local.hache(String(d.mdp || ''))) { return rep(401, { erreur: 'Adresse ou mot de passe inconnu.' }); }
        try { localStorage.setItem(CLE_SESSION_LOCALE, trouve.id); } catch (e) { /* privé */ }
        return rep(200, { compte: local.publie(trouve) });
      }
      if (methode === 'POST' && chemin === '/api/deconnexion') {
        try { localStorage.removeItem(CLE_SESSION_LOCALE); } catch (e) { /* privé */ }
        return rep(200, { ok: true });
      }
      if (methode === 'GET' && chemin === '/api/sante') { return rep(200, { ok: true }); }
      if (chemin === '/api/moi') {
        var moi = local.courant();
        if (!moi) { return rep(401, { erreur: 'Pas de session.' }); }
        if (methode === 'PATCH') {
          ['prenom', 'nom', 'fonction', 'entreprise', 'profil', 'voie', 'siren', 'objectif', 'formule'].forEach(function (k) {
            if (d[k] != null && (d[k] !== '' || k === 'siren')) { moi[k] = String(d[k]); }
          });
          if (DISTANCES.indexOf(String(d.distance)) >= 0) { moi.distance = String(d.distance); }
          if (d.mdp) { moi.mdp = local.hache(String(d.mdp)); }
          moi.maj = new Date().toISOString();
          local.ecrit(l);
        }
        return rep(200, { compte: local.publie(moi) });
      }
      return rep(404, { erreur: 'Route inconnue.' });
    }
  };

  /* ------------------------------------------------------------ Helpers ---- */
  /* Les règles de saisie du dossier, les mêmes que celles du serveur (Echanges.kt). */
  function verifieInscription(d) {
    var e = {};
    if (!String(d.prenom || '').trim()) { e.prenom = 'Veuillez indiquer votre prénom.'; }
    if (!String(d.nom || '').trim()) { e.nom = 'Veuillez indiquer votre nom.'; }
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(String(d.email || '').trim())) { e.email = 'Veuillez saisir une adresse e-mail valide.'; }
    // Avec la connexion unique, le mot de passe vit chez Keycloak.
    if (!sso && String(d.mdp || '').length < 8) { e.mdp = 'Huit caractères au minimum.'; }
    if (!String(d.fonction || '').trim()) { e.fonction = 'Veuillez indiquer votre fonction, telle qu\'elle figurera sur le dossard.'; }
    if (!String(d.entreprise || '').trim()) { e.entreprise = 'Veuillez indiquer votre entreprise, ou votre nom si vous exercez en nom propre.'; }
    if (!d.consent) { e.consent = 'Votre accord est nécessaire pour poursuivre.'; }
    return e;
  }

  function $(s, r) { return (r || document).querySelector(s); }
  function $$(s, r) { return [].slice.call((r || document).querySelectorAll(s)); }
  function racine() { return document.body.getAttribute('data-racine') || '../'; }
  // Pose un texte dans tous les éléments marqués data-t="nom".
  function pose(nom, valeur, r) { $$('[data-t="' + nom + '"]', r).forEach(function (el) { el.textContent = valeur == null ? '' : valeur; }); }

  var LIBELLES = {
    distance: { '5': '5 km', '10': '10 km' },
    formule: { dossard: 'Dossard', premium: 'Dossard Premium', cercle: 'Cercle R.O.I.' },
    voie: { kbis: 'Extrait Kbis', sirene: 'Avis de situation SIRENE', cooptation: 'Attestation employeur ou parrainage' },
    profil: { entrepreneur: 'Entrepreneur, fondateur, indépendant', intrapreneur: 'Intrapreneur', dirigeant: 'Cadre dirigeant', commercial: 'Commercial, business developer', investisseur: 'Investisseur, conseil', autre: 'Autre' },
    etat: { demande: 1, justificatif: 2, valide: 3, paye: 4 },
    piece: { kbis: 'Extrait Kbis', sirene: 'Avis de situation SIRENE', attestation: 'Attestation employeur ou parrainage', autre: 'Autre pièce' },
    etatPiece: { recue: 'Reçue', acceptee: 'Acceptée', refusee: 'Refusée' },
    etatBillet: { emis: 'Valable, dossard à retirer', retire: 'Dossard retiré' },
    journal: {
      preinscription: 'Préinscription enregistrée', dossier_ouvert: 'Dossier constitué', piece_deposee: 'Pièce déposée', piece_retiree: 'Pièce retirée',
      piece_acceptee: 'Pièce acceptée', piece_refusee: 'Pièce refusée', complement_demande: 'Complément demandé', dossier_valide: 'Dossier validé',
      dossier_refuse: 'Dossier non retenu', paiement: 'Règlement reçu', billet_emis: 'Billet émis', billet_annule: 'Billet annulé',
      billet_reemis: 'Billet réémis', code_renouvele: 'Code du billet renouvelé', cession_proposee: 'Cession proposée', cession_retiree: 'Proposition de cession retirée',
      cession_acceptee: 'Dossard cédé', cession_recue: 'Dossard reçu par cession', dossard_retire: 'Dossard retiré', entreprise_verifiee: 'Entreprise retrouvée au répertoire public'
    }
  };
  /* Les champs du dossier complet (compte.details), les mêmes noms que ceux du serveur (Echanges.kt). */
  var DETAILS = ['telephone', 'naissance', 'genre', 'nationalite', 'adresse', 'codePostal', 'ville', 'pays', 'secteur', 'linkedin', 'regime',
    'urgenceNom', 'urgenceTel', 'santeType', 'santeNumero', 'factNom', 'factAdresse', 'factTva'];
  var jour = function (iso) { try { return new Date(iso).toLocaleDateString('fr-FR', { day: 'numeric', month: 'long', year: 'numeric' }); } catch (e) { return ''; } };
  var poids = function (o) { return o >= 1048576 ? (o / 1048576).toFixed(1).replace('.', ',') + ' Mo' : Math.max(1, Math.round(o / 1024)) + ' Ko'; };
  // Un élément, sa classe, son texte : jamais de HTML composé à partir d'une saisie.
  function cree(balise, classe, texte) { var e = document.createElement(balise); if (classe) { e.className = classe; } if (texte != null) { e.textContent = texte; } return e; }
  function vide(e) { while (e && e.firstChild) { e.removeChild(e.firstChild); } }

  function marqueNav(compte) {
    try {
      if (compte) { localStorage.setItem(CLE_NAV, compte.prenom || '1'); } else { localStorage.removeItem(CLE_NAV); }
    } catch (e) { /* privé */ }
    if (window.roiNavCompte) { window.roiNavCompte(); }
  }

  /* Le dossard : un prénom, un métier, une distance. La taille du prénom suit sa longueur. */
  function dossard(racineEl, prenom, metier, distance) {
    if (!racineEl) { return; }
    prenom = String(prenom || '').trim() || 'Prénom';
    metier = String(metier || '').trim() || 'Votre métier';
    var n = prenom.length, p = $('[data-t="prenom"]', racineEl);
    // La taille suit la largeur du dossard (roi.css) ; un prénom long le signale.
    if (p) { p.textContent = prenom; if (n <= 7) { p.removeAttribute('data-long'); } else { p.setAttribute('data-long', n <= 11 ? 'm' : 'l'); } }
    pose('metier', metier, racineEl);
    pose('dist', distanceOk(distance) + ' km', racineEl);
    racineEl.setAttribute('aria-label', 'Dossard : ' + prenom + ', ' + metier + '. Édition 01, Paris La Défense.');
  }

  // Le message d'un champ : data-t="e.<nom>" à l'inscription, "errMdp" dans l'espace.
  function caseErreur(form, k) { return $('[data-t="e.' + k + '"]', form) || (k === 'mdp' ? $('[data-t="errMdp"]', form) : null); }
  function effaceErreur(form, k) {
    var champ = form.elements[k], m = caseErreur(form, k);
    if (champ && champ.removeAttribute) { champ.removeAttribute('aria-invalid'); }
    if (m) { m.textContent = ''; }
    if (k === 'consent') { var c = $('.consent', form); if (c) { c.classList.remove('err'); } }
  }
  function afficheErreurs(form, rep) {
    $$('[aria-invalid]', form).forEach(function (e) { e.removeAttribute('aria-invalid'); });
    $$('.champ-err', form).forEach(function (e) { e.textContent = ''; });
    var consent = $('.consent', form);
    if (consent) { consent.classList.remove('err'); }
    var premier = null;
    Object.keys(rep.champs || {}).forEach(function (k) {
      var champ = form.elements[k], m = caseErreur(form, k);
      if (m) { m.textContent = rep.champs[k]; }
      if (k === 'consent' && consent) { consent.classList.add('err'); }
      if (champ && champ.setAttribute) { champ.setAttribute('aria-invalid', 'true'); premier = premier || champ; }
    });
    var global = $('.form-msg', form);
    if (global) { global.textContent = rep.erreur || ''; }
    // Connexion : pas de message par champ, les deux champs sont marqués.
    if (rep.erreur && !rep.champs && form.id === 'f-connexion') {
      $$('input', form).forEach(function (i) { i.setAttribute('aria-invalid', 'true'); });
    }
    if (premier && form.roiPas) { form.roiPas.vers(premier); }
    if (premier) { premier.focus(); }
  }

  /* Le pas à pas : les groupes .pre-groupe d'un formulaire, un seul à l'écran
     (même système que la préinscription de l'accueil). */
  function pasAPas(form, verifie) {
    var groupes = $$('.pre-groupe', form), reperes = $$('.pre-etapes li', form);
    var retour = $('.pre-retour', form), libelle = $('[data-libelle]', form), fin = libelle ? libelle.textContent : '', pas = 1;
    var groupeDe = function (champ) {
      var c = champ && champ.length && !champ.tagName ? champ[0] : champ;
      return c && c.closest ? groupes.indexOf(c.closest('.pre-groupe')) + 1 : 0;
    };
    var va = function (n, focus) {
      pas = Math.max(1, Math.min(groupes.length, n));
      groupes.forEach(function (g, i) { g.classList.toggle('actif', i === pas - 1); });
      reperes.forEach(function (li, i) {
        li.classList.toggle('fait', i < pas - 1);
        if (i === pas - 1) { li.setAttribute('aria-current', 'step'); } else { li.removeAttribute('aria-current'); }
      });
      if (retour) { retour.hidden = pas === 1; }
      if (libelle) { libelle.textContent = pas < groupes.length ? 'Continuer' : fin; }
      if (focus) {
        var cible = $('[aria-invalid=true]', groupes[pas - 1]) || $('input,select', groupes[pas - 1]);
        if (cible) { cible.focus({ preventScroll: true }); }
      }
    };
    if (retour) { retour.addEventListener('click', function () { afficheErreurs(form, {}); va(pas - 1, true); }); }
    va(1);
    return form.roiPas = {
      // Vrai quand le groupe affiché est juste ; sinon ses erreurs s'affichent.
      controle: function () {
        var toutes = verifie(), ici = {};
        Object.keys(toutes).forEach(function (k) { if (groupeDe(form.elements[k]) === pas) { ici[k] = toutes[k]; } });
        if (!Object.keys(ici).length) { afficheErreurs(form, {}); return true; }
        afficheErreurs(form, { erreur: 'Certains champs appellent une correction.', champs: ici });
        return false;
      },
      dernier: function () { return pas === groupes.length; },
      suivant: function () { va(pas + 1, true); },
      vers: function (champ) { var g = groupeDe(champ); if (g && g !== pas) { va(g); } }
    };
  }
  // Dès qu'on corrige un champ, son message s'efface.
  function ecouteCorrections(form) {
    var surSaisie = function (e) {
      var t = e.target;
      if (!t.name) { return; }
      effaceErreur(form, t.name);
      var global = $('.form-msg', form);
      if (form.id === 'f-connexion') { $$('[aria-invalid]', form).forEach(function (i) { i.removeAttribute('aria-invalid'); }); }
      if (global && !$('[aria-invalid]', form)) { global.textContent = ''; }
    };
    form.addEventListener('input', surSaisie);
    form.addEventListener('change', surSaisie);
  }

  /* Sans serveur, on le dit — mais la note n'existe dans la page que dans ce
     cas : rien de technique ne traîne dans le HTML servi. */
  function noteModeLocal() {
    if (!api.modeLocal || $('.note-local')) { return; }
    var cible = $('form') || $('main .wrap') || $('main');
    if (!cible) { return; }
    var p = document.createElement('p');
    p.className = 'note-local encart';
    p.textContent = 'Aperçu hors ligne : votre saisie n\'est conservée que dans ce navigateur.';
    // Dans le formulaire, pas à côté : son parent est une grille à deux colonnes.
    if (cible.tagName === 'FORM') { cible.insertBefore(p, cible.firstChild); } else { cible.parentNode.insertBefore(p, cible); }
  }

  function donnees(form) {
    var fd = new FormData(form), o = {};
    fd.forEach(function (v, k) { o[k] = v; });
    o.consent = !!form.elements.consent && form.elements.consent.checked;
    return o;
  }

  function enCours(form, oui) {
    var b = $('button[type=submit]', form);
    if (!b) { return; }
    b.disabled = oui;
    b.setAttribute('aria-busy', oui ? 'true' : 'false');
  }

  /* -------------------------------------------------------- Inscription ---- */
  var fInscription = $('#f-inscription');
  if (fInscription) {
    var el = fInscription.elements;
    // Une formule ou une distance peut être pré-choisie depuis l'accueil (?formule=premium&distance=10).
    var q = new URLSearchParams(location.search);
    ['formule', 'distance'].forEach(function (k) {
      var v = q.get(k);
      if (v && $('input[name=' + k + '][value="' + v.replace(/[^a-z0-9]/g, '') + '"]', fInscription)) {
        $$('input[name=' + k + ']', fInscription).forEach(function (r) { r.checked = (r.value === v); });
      }
    });

    /* La préinscription reprise : ce navigateur l'a gardée (clé roi.pre, posée
       par preinscription.js), ou le lien porte le jeton (?pre=…) et le serveur
       la rend (GET /api/onboarding). Rien n'est repris si un champ est déjà saisi. */
    var reprend = function (pre) {
      if (!pre || !pre.reference || pre.compte || el.prenom.value || el.email.value) { return; }
      ['prenom', 'nom', 'email', 'fonction', 'entreprise', 'siren', 'profil', 'objectif'].forEach(function (k) { if (pre[k] && el[k]) { el[k].value = pre[k]; } });
      if (DISTANCES.indexOf(String(pre.distance)) >= 0) {
        $$('input[name=distance]', fInscription).forEach(function (r) { r.checked = (r.value === String(pre.distance)); });
      }
      pose('pre.reference', pre.reference);
      $$('.note-pre').forEach(function (n) { n.hidden = false; });
      apercu();
      if (!sso) { el.mdp.focus({ preventScroll: true }); }
    };
    /* Connexion unique : sans session, l'accès se crée d'abord chez Keycloak ;
       avec, le dossier s'ouvre sur l'adresse que Keycloak a vérifiée. */
    var avecSso = function () {
      var acces = $('#sso-acces');
      api.appel('GET', '/api/moi').then(function (rep) {
        if (rep._status >= 400) {
          fInscription.hidden = true;
          if (acces) { acces.hidden = false; }
          var adresse = (preLocale && preLocale.email) || '';
          if (adresse) { $$('#sso-creer,#sso-entrer').forEach(function (a) { a.href += '&email=' + encodeURIComponent(adresse); }); }
          return;
        }
        var c = rep.compte;
        // Dossier déjà constitué : sa place est dans l'espace.
        if (c.etat !== 'preinscrit') { marqueNav(c); location.replace(racine() + 'espace/'); return; }
        el.prenom.value = ''; el.email.value = '';
        reprend(c);
        el.email.value = c.email; el.email.readOnly = true;
      });
    };
    var preLocale = null;
    try { preLocale = JSON.parse(localStorage.getItem('roi.pre')); } catch (e) { /* stockage indisponible */ }

    // L'aperçu se remplit pendant la saisie : le dossard, puis ce qui ira sur le profil.
    var apercu = function () {
      var dist = el.distance.value || '10', v = local.vague();
      dossard($('.dossard'), el.prenom.value, el.fonction.value, dist);
      pose('apEntreprise', el.entreprise.value.trim() || 'Votre entreprise');
      pose('apObjectif', OBJECTIFS[el.objectif.value] || '');
      pose('apTarif', v.prix + ' € · ' + v.nom);
    };
    fInscription.addEventListener('input', apercu);
    fInscription.addEventListener('change', apercu);
    ecouteCorrections(fInscription);
    var etapes = pasAPas(fInscription, function () { return verifieInscription(donnees(fInscription)); });
    apercu();
    api.appel('GET', '/api/sante').then(function (rep) {
      noteModeLocal();
      modeSso(rep.sso);
      if (sso) { avecSso(); }
    }).catch(function () { /* la note attendra l'envoi */ });
    if (preLocale && preLocale.reference) { reprend(preLocale); }
    else if (q.get('pre')) {
      fetch('/api/onboarding?jeton=' + encodeURIComponent(q.get('pre')), { headers: { Accept: 'application/json' } })
        .then(function (r) { return r.ok ? r.json() : null; })
        .then(function (j) { if (j && j.onboarding) { reprend(j.onboarding); } })
        .catch(function () { /* sans serveur, le formulaire reste vide */ });
    }

    fInscription.addEventListener('submit', function (e) {
      e.preventDefault();
      // « Continuer » (ou Entrée) : l'étape affichée est vérifiée, puis la suivante s'ouvre.
      if (!etapes.controle()) { return; }
      if (!etapes.dernier()) { etapes.suivant(); return; }
      enCours(fInscription, true);
      api.appel('POST', '/api/inscription', donnees(fInscription)).then(function (rep) {
        noteModeLocal();
        if (rep._status >= 400) { afficheErreurs(fInscription, rep); enCours(fInscription, false); return; }
        marqueNav(rep.compte);
        // L'accueil saura que la préinscription est devenue un dossier.
        if (preLocale && preLocale.email === rep.compte.email) {
          preLocale.compte = true;
          try { localStorage.setItem('roi.pre', JSON.stringify(preLocale)); } catch (e2) { /* privé */ }
        }
        location.href = racine() + 'espace/' + (rep._local ? '?local=1' : '') + '#bienvenue';
      }).catch(function () {
        afficheErreurs(fInscription, { erreur: 'Le service est momentanément indisponible. Veuillez réessayer dans un instant, ou nous écrire à contact@runoninvestment.com.' });
        enCours(fInscription, false);
      });
    });
  }

  /* ---------------------------------------------------------- Connexion ---- */
  var fConnexion = $('#f-connexion');
  if (fConnexion) {
    ecouteCorrections(fConnexion);
    api.appel('GET', '/api/sante').then(function (rep) { noteModeLocal(); modeSso(rep.sso); }).catch(function () { /* la note attendra l'envoi */ });
    // Au retour d'une connexion unique qui n'a pas abouti, la raison est dite.
    var retourSso = SSO_MESSAGES[new URLSearchParams(location.search).get('sso')];
    if (retourSso) { $('.form-msg', fConnexion).textContent = retourSso; }
    fConnexion.addEventListener('submit', function (e) {
      e.preventDefault();
      enCours(fConnexion, true);
      // Connexion unique : le bouton mène à la page de connexion de Keycloak.
      if (sso) { location.href = '/api/sso/connexion?suite=espace'; return; }
      api.appel('POST', '/api/connexion', donnees(fConnexion)).then(function (rep) {
        noteModeLocal();
        if (rep._status >= 400) { afficheErreurs(fConnexion, rep); enCours(fConnexion, false); return; }
        marqueNav(rep.compte);
        var suite = new URLSearchParams(location.search).get('suite');
        location.href = racine() + (suite && /^[a-z-]+\/$/.test(suite) ? suite : 'espace/');
      }).catch(function () {
        afficheErreurs(fConnexion, { erreur: 'Le service est momentanément indisponible. Veuillez réessayer dans un instant.' });
        enCours(fConnexion, false);
      });
    });
  }

  /* ------------------------------------------------------------- Espace ---- */
  var fProfil = $('#f-profil');
  if (fProfil) {
    var dernierDossier = null;
    var rend = function (c, dossier) {
      if (dossier !== undefined) { dernierDossier = dossier; }
      dossier = dernierDossier;
      $$('[data-if="pret"]').forEach(function (s) { s.hidden = false; });
      // Sans serveur (aperçu), ni pièces ni billet : ces blocs restent fermés.
      $$('[data-if="serveur"]').forEach(function (s) { s.hidden = !dossier; });
      var nomFormule = LIBELLES.formule[c.formule] || c.formule, nomVoie = LIBELLES.voie[c.voie] || c.voie;
      pose('c.prenom', c.prenom);
      pose('c.reference', c.reference);
      pose('vagueNom', c.vague ? c.vague.nom : '');
      dossard($('.dossard'), c.prenom, c.fonction, c.distance);

      // Les quatre étapes du dossier.
      // Un dossier réglé a franchi les quatre ; un dossier non retenu s'arrête à la validation.
      var n = c.etat === 'paye' ? 5 : c.etat === 'refuse' ? 3 : (LIBELLES.etat[c.etat] || 1);
      $$('.etape').forEach(function (li, i) {
        var k = i + 1;
        if (k === n) { li.setAttribute('aria-current', 'step'); } else { li.removeAttribute('aria-current'); }
        pose('e' + k + '.l', k < n ? '✓ Fait' : k === n ? (c.etat === 'refuse' ? 'Non retenu' : 'En cours') : 'À venir', li);
      });
      rendDossier(c, dossier);

      // Un dossier ouvert avant le retrait du semi-marathon garde sa distance en base : on invite à en choisir une.
      pose('distance', LIBELLES.distance[c.distance] || 'À choisir : 5 km ou 10 km');
      pose('objectif', OBJECTIFS[c.objectif] || 'À renseigner');
      pose('formule', nomFormule);
      pose('cercleNote', c.formule === 'cercle' ? 'Le Cercle se rejoint sur cooptation. Votre demande est enregistrée ; une réponse vous sera apportée sous 48 heures ouvrées.' : '');
      // Seul le tarif de la vague est affiché : les conditions d'une formule
      // Premium ou Cercle sont précisées à la validation, pas ici.
      pose('prix', c.vague ? c.vague.prix + ' € · vague ' + c.vague.nom : '');
      pose('prixNote', (c.formule !== 'dossard' ? 'Tarif de la vague. Les conditions de la formule ' + nomFormule + ' vous sont précisées à la validation. ' : '') + 'Réglé après validation. Si votre dossier n\'est pas retenu, aucun règlement ne vous est demandé.');
      pose('profil', LIBELLES.profil[c.profil] || c.profil);
      pose('voie', nomVoie);

      // Le pont vers l'app : le même dossard, sur une autre origine. Elle
      // relit le dossier avec la référence et l'e-mail (GET /api/dossier).
      var lienApp = $('#es-app');
      if (lienApp) { lienApp.href = APP + '/?dossier=' + encodeURIComponent(c.reference) + '&email=' + encodeURIComponent(c.email || ''); }

      // Formules : la carte de la formule courante passe à l'encre.
      $$('.formule-choix').forEach(function (carte) {
        var f = carte.getAttribute('data-formule'), on = f === c.formule, b = $('.formule-btn', carte);
        carte.classList.toggle('courante', on);
        if (!b) { return; }
        b.disabled = on;
        b.firstElementChild.textContent = on ? 'Votre formule' : (f === 'cercle' ? 'Demander une place' : f === 'premium' ? 'Passer en Premium' : 'Revenir au Dossard');
        b.lastElementChild.textContent = on ? '✓' : '→';
      });

      // Formulaire de profil pré-rempli.
      ['prenom', 'nom', 'fonction', 'entreprise', 'profil', 'voie', 'siren', 'objectif'].forEach(function (k) { if (fProfil.elements[k]) { fProfil.elements[k].value = c[k] || ''; } });
      var repertoire = $('#es-repertoire');
      if (repertoire) { repertoire.hidden = !c.entrepriseVerifiee; pose('repertoire', c.entrepriseVerifiee || ''); }
      DETAILS.forEach(function (k) { if (fProfil.elements[k]) { fProfil.elements[k].value = (c.details && c.details[k]) || ''; } });
      // Le dossier est validé au nom d'une personne : son identité ne se corrige plus seule.
      var fige = c.etat === 'valide' || c.etat === 'paye';
      ['prenom', 'nom'].forEach(function (k) { fProfil.elements[k].readOnly = fige; });
      if (fProfil.elements.naissance) { fProfil.elements.naissance.readOnly = fige && !!(c.details && c.details.naissance); }
      fProfil.elements.voie.disabled = fige;
      $$('input[name=distance]', fProfil).forEach(function (r) { r.checked = (r.value === c.distance); });
      marqueNav(c);
    };

    /* Le dossier autour de la fiche : ce qu'il manque, les pièces, le billet, le journal. */
    var fPiece = $('#f-piece'), fCession = $('#f-cession'), compteCourant = null;
    var rendDossier = function (c, d) {
      compteCourant = c;
      var decision = $('#es-decision');
      if (decision) {
        decision.hidden = !(d && d.decisionMotif);
        pose('decisionTitre', c.etat === 'refuse' ? 'Dossier non retenu.' : 'Complément demandé.');
        pose('decisionMotif', d ? d.decisionMotif : '');
      }
      var billet = d && d.billet;
      pose('numero', billet ? 'Nº ' + billet.numero : c.etat === 'valide' ? 'Attribué dès votre règlement reçu' : 'Attribué au règlement');
      pose('numeroCourt', billet ? 'Nº ' + billet.numero : '');
      if (!d) { return; }

      // Ce qu'il reste à compléter.
      var pc = d.completude.pourcent;
      pose('pourcent', pc);
      $$('#es-jauge i').forEach(function (i, n) { i.classList.toggle('fait', n < Math.round(pc / 10)); });
      var rubriques = $('#es-rubriques'); vide(rubriques);
      d.completude.rubriques.forEach(function (r) {
        var li = cree('li', r.faite ? 'fait' : '');
        li.appendChild(cree('b', '', r.titre));
        li.appendChild(cree('span', '', r.faite ? '✓ Complet' : r.manque.join(', ')));
        rubriques.appendChild(li);
      });

      // Les pièces.
      var liste = $('#es-pieces'); vide(liste);
      d.pieces.forEach(function (p) {
        var li = cree('li'), nom = cree('span');
        nom.appendChild(cree('b', 'bloc-ligne', LIBELLES.piece[p.type] || p.type));
        nom.appendChild(document.createTextNode(p.nom + ' · ' + poids(p.taille) + ' · déposée le ' + jour(p.deposeeLe)));
        if (p.motif) { nom.appendChild(cree('span', 'bloc-ligne gras c-terre', 'Motif : ' + p.motif)); }
        li.appendChild(nom);
        var actions = cree('span', 'gap-3 flex ai-centre');
        actions.appendChild(cree('span', 'pastille' + (p.etat === 'acceptee' ? ' ok' : p.etat === 'refusee' ? ' non' : ''), p.supprimee ? 'Supprimée' : LIBELLES.etatPiece[p.etat]));
        if (!p.supprimee) {
          var voir = cree('a', 'gras c-terre', 'Voir'); voir.href = '/api/moi/pieces/' + p.id; voir.target = '_blank'; voir.rel = 'noopener';
          actions.appendChild(voir);
        }
        if (d.depotOuvert && p.etat !== 'acceptee') {
          var retirer = cree('button', 'btn-lien', 'Retirer'); retirer.type = 'button';
          retirer.setAttribute('aria-label', 'Retirer la pièce ' + p.nom);
          retirer.addEventListener('click', function () {
            retirer.disabled = true;
            api.appel('DELETE', '/api/moi/pieces/' + p.id).then(function (rep) {
              if (rep._status >= 400) { retirer.disabled = false; $('.form-msg', fPiece).textContent = rep.erreur || ''; return; }
              rend(rep.compte, rep.dossier);
            }).catch(function () { retirer.disabled = false; });
          });
          actions.appendChild(retirer);
        }
        li.appendChild(actions);
        liste.appendChild(li);
      });
      $('#es-pieces-vide').hidden = d.pieces.length > 0;
      fPiece.hidden = !d.depotOuvert;
      var clos = $('#es-depot-clos');
      clos.hidden = d.depotOuvert;
      clos.textContent = c.etat === 'refuse' ? 'Votre dossier n\'a pas été retenu. Pour toute question : dossiers@runoninvestment.com.'
        : c.etat === 'paye' ? 'Votre dossard est confirmé : vos pièces ont été supprimées, comme annoncé.'
        : 'Votre dossier est validé : il n\'attend plus de pièce.';

      // Le billet.
      var bloc = $('#es-billet');
      bloc.hidden = !billet;
      $('#es-cession').hidden = !(billet && billet.etat === 'emis');
      pose('billetTitre', billet ? (billet.etat === 'retire' ? 'Votre dossard est retiré.' : 'Votre billet est émis.')
        : c.etat === 'valide' ? 'Votre dossier est validé.' : 'Votre billet est émis au règlement.');
      pose('billetTexte', billet ? (billet.etat === 'retire' ? 'Rendez-vous sur la ligne de départ, au pied de la Grande Arche.' : 'Il porte votre numéro de dossard. Présentez son code au retrait des dossards, sur votre téléphone ou imprimé, avec une pièce d\'identité.')
        : c.etat === 'valide' ? 'Le lien de règlement vous est adressé par e-mail. Dès le règlement reçu, votre billet apparaît ici avec votre numéro de dossard.'
        : 'Une fois votre dossier validé puis réglé, votre billet apparaît ici : un numéro de dossard, et le code à présenter au retrait.');
      if (billet) {
        bloc.classList.toggle('retire', billet.etat === 'retire');
        pose('b.numero', billet.numero);
        pose('b.titulaire', billet.prenom + ' ' + billet.nom);
        pose('b.distance', (LIBELLES.distance[billet.distance] || billet.distance) + ' · départ commun');
        pose('b.etat', LIBELLES.etatBillet[billet.etat] || billet.etat);
        // Le code du billet change quand il est renouvelé : l'image suit.
        if (billet.etat === 'emis') { $('#es-qr').src = '/api/moi/billet/qr.svg?c=' + encodeURIComponent(String(billet.code).slice(-8)); }
        $('#es-billet-actions').hidden = billet.etat !== 'emis';
        $('#es-renouveler-aide').hidden = billet.etat !== 'emis';
        var alertes = $('#es-alertes'); vide(alertes);
        (billet.alertes || []).forEach(function (a) { alertes.appendChild(cree('li', 'alerte', 'À régulariser avant le retrait : ' + a)); });
      }
      $('#es-cession-encours').hidden = !d.cession;
      fCession.hidden = !!d.cession;
      if (d.cession) { pose('cessionTexte', 'Votre dossard est proposé à ' + d.cession.email + ' jusqu\'au ' + jour(d.cession.expireLe) + '. Il reste le vôtre tant que cette personne ne l\'a pas accepté.'); }

      // Un dossard qu'on me propose.
      var recues = $('#es-cessions-recues'); vide(recues);
      recues.hidden = !d.cessionsRecues.length;
      d.cessionsRecues.forEach(function (x) {
        var p = cree('p', 'encart');
        p.appendChild(cree('b', 'cap-s c-terre', 'Un dossard vous est proposé. '));
        p.appendChild(document.createTextNode(x.de + ' vous cède son dossard, jusqu\'au ' + jour(x.expireLe) + '. '));
        if (x.possible) {
          var b = cree('button', 'btn-lien gras', 'Accepter ce dossard'); b.type = 'button';
          b.addEventListener('click', function () {
            b.disabled = true;
            api.appel('POST', '/api/moi/cessions/' + x.id + '/acceptation').then(function (rep) {
              if (rep._status >= 400) { b.disabled = false; p.appendChild(cree('span', 'bloc-ligne gras c-terre', rep.erreur || '')); return; }
              rend(rep.compte, rep.dossier);
              $('#billet').scrollIntoView();
            }).catch(function () { b.disabled = false; });
          });
          p.appendChild(b);
        } else {
          p.appendChild(document.createTextNode(c.etat === 'paye' ? 'Vous avez déjà le vôtre.' : 'Vous pourrez l\'accepter dès que votre dossier sera validé.'));
        }
        recues.appendChild(p);
      });

      // Le journal.
      var journal = $('#es-journal'); vide(journal);
      d.historique.slice(0, 12).forEach(function (h) {
        var li = cree('li');
        li.appendChild(cree('time', '', jour(h.le)));
        li.appendChild(cree('b', 'gras', LIBELLES.journal[h.type] || h.type));
        if (h.detail) { li.appendChild(document.createTextNode(' · ' + h.detail)); }
        journal.appendChild(li);
      });
    };

    // Déposer une pièce : le fichier part tel quel (multipart), le serveur vérifie ce qu'il est vraiment.
    if (fPiece) {
      fPiece.addEventListener('submit', function (e) {
        e.preventDefault();
        var champ = fPiece.elements.fichier, f = champ.files && champ.files[0], msg = $('.form-msg', fPiece);
        var dit = function (m) { $('[data-t="e.fichier"]', fPiece).textContent = m || ''; if (m) { champ.setAttribute('aria-invalid', 'true'); champ.focus(); } else { champ.removeAttribute('aria-invalid'); } };
        msg.textContent = '';
        if (!f) { dit('Choisissez le fichier à déposer.'); return; }
        if (f.size > 5 * 1024 * 1024) { dit('Ce fichier dépasse 5 Mo.'); return; }
        dit('');
        var corps = new FormData(); corps.append('type', fPiece.elements.type.value); corps.append('fichier', f);
        enCours(fPiece, true);
        fetch('/api/moi/pieces', { method: 'POST', body: corps, credentials: 'same-origin' })
          .then(function (r) { return r.json().then(function (j) { j._status = r.status; return j; }); })
          .then(function (rep) {
            enCours(fPiece, false);
            if (rep._status >= 400) { dit((rep.champs && rep.champs.fichier) || rep.erreur || 'Le dépôt n\'a pas abouti.'); return; }
            fPiece.reset();
            rend(rep.compte, rep.dossier);
            $('.form-msg', fPiece).textContent = 'Pièce déposée. Votre dossier est transmis pour validation.';
          })
          .catch(function () { enCours(fPiece, false); dit('Le dépôt n\'a pas abouti. Veuillez réessayer dans un instant.'); });
      });
      fPiece.elements.fichier.addEventListener('change', function () { $('[data-t="e.fichier"]', fPiece).textContent = ''; fPiece.elements.fichier.removeAttribute('aria-invalid'); });
    }

    // Le billet : imprimer, renouveler le code, céder.
    var bImprimer = $('#es-imprimer'), bRenouveler = $('#es-renouveler');
    if (bImprimer) { bImprimer.addEventListener('click', function () { window.print(); }); }
    if (bRenouveler) {
      bRenouveler.addEventListener('click', function () {
        if (!window.confirm('Renouveler le code de votre billet ? L\'ancien code, y compris imprimé, sera refusé au retrait.')) { return; }
        bRenouveler.disabled = true;
        api.appel('POST', '/api/moi/billet/code').then(function (rep) {
          bRenouveler.disabled = false;
          if (rep._status >= 400) { $('#es-billet-msg').textContent = rep.erreur || ''; return; }
          rend(rep.compte, rep.dossier);
          $('#es-billet-msg').textContent = 'Nouveau code émis. L\'ancien n\'est plus valable.';
        }).catch(function () { bRenouveler.disabled = false; });
      });
    }
    if (fCession) {
      ecouteCorrections(fCession);
      fCession.addEventListener('submit', function (e) {
        e.preventDefault();
        enCours(fCession, true);
        api.appel('POST', '/api/moi/billet/cession', { email: fCession.elements.email.value }).then(function (rep) {
          enCours(fCession, false);
          if (rep._status >= 400) { afficheErreurs(fCession, rep.champs ? { champs: rep.champs } : { erreur: rep.erreur }); return; }
          fCession.reset();
          rend(rep.compte, rep.dossier);
        }).catch(function () { enCours(fCession, false); });
      });
      $('#es-cession-retirer').addEventListener('click', function () {
        api.appel('DELETE', '/api/moi/billet/cession').then(function (rep) { if (rep._status < 400) { rend(rep.compte, rep.dossier); } });
      });
    }

    var versConnexion = function () { location.replace(racine() + 'connexion/?suite=espace/'); };
    api.appel('GET', '/api/sante').then(function (rep) { modeSso(rep.sso); }).catch(function () { /* le dernier mode connu reste */ });
    api.appel('GET', '/api/moi').then(function (rep) {
      noteModeLocal();
      if (rep._status >= 400) { marqueNav(null); versConnexion(); return; }
      // Une préinscription connectée n'a pas encore de dossier : elle le constitue d'abord.
      if (rep.compte.etat === 'preinscrit') { location.replace(racine() + 'inscription/'); return; }
      rend(rep.compte, rep.dossier || null);
      if (location.hash === '#bienvenue') { $$('[data-if="bienvenue"]').forEach(function (b) { b.hidden = false; }); }
    }).catch(versConnexion);

    // Changer de formule.
    $$('.formule-choix').forEach(function (carte) {
      var b = $('.formule-btn', carte);
      if (!b) { return; }
      b.addEventListener('click', function () {
        var f = carte.getAttribute('data-formule');
        b.disabled = true;
        api.appel('PATCH', '/api/moi', { formule: f }).then(function (rep) {
          if (rep._status >= 400) { b.disabled = false; return; }
          rend(rep.compte, rep.dossier);
          var m = $('#es-formule-msg');
          if (m) { m.textContent = f === 'cercle' ? 'Demande transmise. Le Cercle se rejoint sur cooptation ; une réponse vous sera apportée sous 48 heures ouvrées.' : 'Formule mise à jour.'; }
        }).catch(function () { b.disabled = false; });
      });
    });

    // Mettre à jour le profil.
    ecouteCorrections(fProfil);
    fProfil.addEventListener('submit', function (e) {
      e.preventDefault();
      enCours(fProfil, true);
      var d = donnees(fProfil);
      delete d.consent;
      if (!d.mdp) { delete d.mdp; }
      api.appel('PATCH', '/api/moi', d).then(function (rep) {
        enCours(fProfil, false);
        if (rep._status >= 400) {
          // Dans l'espace, l'erreur se lit sous le champ concerné, pas à côté du bouton.
          var champs = rep.champs || { mdp: rep.erreur };
          afficheErreurs(fProfil, { champs: champs });
          $('.form-msg', fProfil).textContent = 'Certains champs appellent une correction.';
          return;
        }
        afficheErreurs(fProfil, {});
        rend(rep.compte, rep.dossier);
        fProfil.elements.mdp.value = '';
        $('.form-msg', fProfil).textContent = 'Modifications enregistrées. Votre dossard est à jour.';
      }).catch(function () { enCours(fProfil, false); });
    });
  }

  /* -------------------------------------------------------- Déconnexion ---- */
  $$('.deconnexion').forEach(function (b) {
    b.addEventListener('click', function (e) {
      e.preventDefault();
      api.appel('POST', '/api/deconnexion').then(function (rep) {
        marqueNav(null);
        // Connexion unique : la session Keycloak se ferme aussi, puis retour à l'accueil.
        location.href = rep && rep.sso ? '/api/sso/deconnexion' : racine();
      });
    });
  });
})();
