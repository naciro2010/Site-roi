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
    demande: [2, 'Dossier reçu.', 'Prochaine étape : déposer votre justificatif depuis votre espace.'],
    justificatif: [3, 'Justificatif reçu.', 'Votre dossier est en cours de validation ; la réponse vous parvient sous 48 heures ouvrées.'],
    valide: [4, 'Dossier validé.', 'Le lien de règlement vous est adressé par e-mail ; votre billet est émis dès le règlement reçu.'],
    paye: [5, 'Dossard confirmé.', 'Votre billet vous attend dans votre espace, avec le code à présenter au retrait.'],
    refuse: [3, 'Dossier non retenu.', 'Le motif figure dans votre espace. Pour toute question : dossiers@runoninvestment.com.']
  };

  function $(s, r) { return (r || d).querySelector(s); }
  function $$(s, r) { return [].slice.call((r || d).querySelectorAll(s)); }
  function pose(nom, valeur) { $$('[data-t="' + nom + '"]').forEach(function (el) { el.textContent = valeur == null ? '' : valeur; }); }
  function lit(cle) { try { return JSON.parse(localStorage.getItem(cle)); } catch (e) { return null; } }
  function ecrit(cle, v) { try { if (v == null) { localStorage.removeItem(cle); } else { localStorage.setItem(cle, JSON.stringify(v)); } } catch (e) { /* navigation privée */ } }

  var bloc = $('#preinscription'), form = $('#f-preinscription'), fait = $('#pre-ok'), rappel = $('.cta-fixe'), retrouve = $('#f-retrouver');
  if (!bloc || !form || !fait) { return; }
  var paie = $('#pre-paie');
  /* Le règlement : « simulation » tant qu'aucun prestataire n'est branché (le
     serveur le dit, GET api/sante). Rien n'est débité, aucune carte n'est saisie. */
  var modePaiement = '';
  var MOYENS = { applepay: 'Apple Pay', googlepay: 'Google Pay', paypal: 'PayPal', carte: 'Carte bancaire' };

  // Le code d'invitation d'un membre, s'il est dans l'adresse.
  var invitation = (new URLSearchParams(location.search).get('invitation') || '').toUpperCase().replace(/[^A-Z0-9]/g, '').slice(0, 20);

  /* ---- L'état « déjà préinscrit » ---- */
  function affiche(pre, focus) {
    var oui = !!(pre && pre.reference);
    form.hidden = oui; fait.hidden = !oui;
    if (paie) { paie.hidden = true; }
    if (retrouve && oui) { retrouve.hidden = true; }
    if (rappel) { rappel.hidden = oui; }
    if (!oui) { return; }
    /* « paye » : un billet a été émis par la billetterie. Un règlement simulé (reçu SIM-) n'en émet pas :
       il ne change pas l'état du dossier. */
    var recu = pre.paiement || null, dossard = pre.etat === 'paye';
    var simule = !!(recu && recu.mode === 'simulation'), regle = dossard || simule;
    pose('pre.cap', dossard ? 'Dossard confirmé' : 'Préinscription enregistrée');
    pose('pre.titre', dossard ? 'Votre dossard est confirmé' : 'Votre place est réservée');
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
    pose('pre.statut', pre.dossard ? 'Dossard nº ' + pre.dossard + ' confirmé.' : s[1]); pose('pre.suite', s[2]); pose('pre.copie', '');
    // Un règlement simulé se dit tel quel : rien n'a été débité, et le dossard reste à confirmer par l'organisation.
    if (simule && !dossard) { pose('pre.suite', 'Paiement reçu en mode test : aucun montant n\'a été débité. L\'application vous est ouverte ; votre dossard sera confirmé une fois votre dossier validé.'); }
    var ligneRecu = $('#pre-recu');
    if (ligneRecu) {
      ligneRecu.hidden = !recu;
      if (recu) { pose('pre.recu', recu.reference + ' · ' + (recu.detail || MOYENS[recu.moyen] || recu.moyen) + (simule ? ' · mode test' : '')); }
    }
    // Tant que le dossard n'est pas réglé, le règlement reste à portée de main.
    var regler = $('#pre-regler');
    if (regler) { regler.hidden = regle || modePaiement !== 'simulation' || !pre.jeton && !modeLocal; }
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
    // Un seul bouton plein : le règlement s'il reste à faire, l'application une fois le dossard confirmé, le dossier sinon.
    var plein = regler && !regler.hidden ? regler : regle && app ? app : dossier;
    [app, dossier].forEach(function (b) {
      if (!b) { return; }
      b.classList.toggle('btn-terre', b === plein); b.classList.toggle('btn-contour', b !== plein);
    });
    // Le bouton plein passe en tête.
    if (plein && plein.parentNode && plein.parentNode.firstElementChild !== plein) { plein.parentNode.insertBefore(plein, plein.parentNode.firstElementChild); }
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
    if (chemin === 'api/sante') { return rep(200, { ok: true, vague: vague, paiement: 'simulation' }); }
    if (chemin.indexOf('api/paiement') === 0) {
      var moi = lit(CLE);
      if (methode !== 'POST' || !moi) { return rep(200, { mode: 'simulation', paiement: moi && moi.paiement || null }); }
      var fin = c.carte && c.carte.fin, refus = { '0002': 'Votre banque a refusé ce paiement. Essayez une autre carte ou un autre moyen.', '9995': 'Le paiement a été refusé : fonds insuffisants. Essayez une autre carte.', '0069': 'Cette carte a expiré. Essayez une autre carte.' };
      if (c.moyen === 'carte' && refus[fin]) { return rep(402, { erreur: refus[fin], refus: 'refus' }); }
      var detail = c.moyen === 'carte' ? ({ visa: 'Visa', mastercard: 'Mastercard', amex: 'American Express' }[c.carte.marque] || 'Carte') + ' •••• ' + fin : MOYENS[c.moyen];
      return rep(200, { preinscription: moi, paiement: moi.paiement || { reference: 'SIM-APERCU', mode: 'simulation', moyen: c.moyen, detail: detail, montant: (moi.vague || vague).prix } });
    }
    if (chemin.indexOf('api/invitation') === 0 || chemin.indexOf('api/onboarding') === 0 || chemin.indexOf('api/dossier') === 0) { return rep(404, { erreur: 'Aperçu sans serveur.' }); }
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
    var liste = $('#pre-entreprise-liste'), aide = $('#pre-entreprise-aide'), choix = $('#pre-entreprise-choix');
    var AIDE = aide ? aide.textContent : '';
    function retient(e) {
      if (choix) { choix.hidden = !e; }
      if (aide) { aide.hidden = !!e; aide.textContent = AIDE; }
      if (!e) { return; }
      pose('ent.nom', e.nom);
      pose('ent.detail', 'SIREN ' + e.siren.replace(/(\d{3})(?=\d)/g, '$1 ') + ([e.cp, e.ville].filter(Boolean).length ? ' · ' + [e.cp, e.ville].filter(Boolean).join(' ') : ''));
    }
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
      retient(e);
      // L'entreprise est trouvée : la suite, sans détour.
      if (form.elements.fonction && !form.elements.fonction.value) { form.elements.fonction.focus({ preventScroll: true }); }
    }
    function montre(l) {
      ferme(); trouvees = l;
      l.forEach(function (e, i) {
        var li = d.createElement('li'), nom = d.createElement('b'), lieu = d.createElement('span');
        li.id = 'pre-entreprise-' + i; li.setAttribute('role', 'option'); li.setAttribute('aria-selected', 'false');
        nom.textContent = e.nom;
        lieu.textContent = [e.cp, e.ville].filter(Boolean).join(' ') + ' · SIREN ' + e.siren + (e.active === false ? ' · cessée' : '');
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
        .then(function (j) {
          if (moi !== tour || d.activeElement !== champ) { return; }
          montre(j.entreprises || []);
          if (aide && !(j.entreprises || []).length) { aide.textContent = 'Aucune proposition pour cette saisie : vous pouvez garder le nom tel que vous l\'avez écrit.'; }
        })
        .catch(function () { /* sans annuaire, le champ reste un champ */ });
    }
    champ.addEventListener('input', function () {
      // Le nom a changé : le SIREN choisi ne vaut plus.
      siren.value = ''; retient(null);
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
    $$('[data-action="entChanger"]', form).forEach(function (b) {
      b.addEventListener('click', function () { champ.value = ''; siren.value = ''; retient(null); champ.focus(); });
    });
    form.addEventListener('reset', function () { retient(null); });
  })();

  /* ---- Le règlement du dossard ----
     Après la préinscription, le dossard se règle dans la caisse (assets/caisse.js) :
     Apple Pay, Google Pay, PayPal ou carte bancaire. Le prestataire est simulé
     côté serveur tant que le compte n'est pas ouvert : rien n'est débité, et le
     navigateur n'envoie jamais que la marque et les quatre derniers chiffres de la carte. */
  function ouvrePaie(pre, focus) {
    if (!paie || !pre) { return; }
    var prix = pre.vague ? euros(pre.vague.prix) : '';
    pose('paie.reference', pre.reference);
    pose('paie.detail', 'Dossard R.O.I.' + (DISTANCES[pre.distance] ? ' · ' + DISTANCES[pre.distance] : ''));
    pose('paie.montant', prix);
    pose('paie.libelle', 'Payer ' + prix);
    pose('paie.msg', '');
    form.hidden = true; fait.hidden = true; paie.hidden = false;
    if (rappel) { rappel.hidden = true; }
    if (window.roiCaisse) { window.roiCaisse.prepare(pre); }
    if (focus) { paie.focus({ preventScroll: true }); bloc.scrollIntoView({ block: 'nearest' }); }
  }
  function euros(n) { return Number(n).toLocaleString('fr-FR', { style: 'currency', currency: 'EUR' }); }
  /* Le règlement lui-même, appelé par la caisse. Rend { ok, message } ;
     en cas de succès, la préinscription passe à l'état réglé. */
  window.roiRegler = function (moyen, carte) {
    var pre = lit(CLE);
    if (!pre) { return Promise.resolve({ ok: false, message: 'Préinscription introuvable dans ce navigateur.' }); }
    var corps = { jeton: pre.jeton, moyen: moyen };
    if (carte) { corps.carte = carte; }
    return appel('POST', 'api/paiement', corps).then(function (rep) {
      if (rep._status >= 400 || !rep.preinscription) {
        return { ok: false, refus: rep.refus || '', message: (rep.champs && (rep.champs.carte || rep.champs.moyen)) || rep.erreur || 'Le paiement n\'a pas abouti. Veuillez réessayer.' };
      }
      var suite = rep.preinscription;
      suite.jeton = pre.jeton; suite.siren = pre.siren || ''; suite.paiement = rep.paiement;
      ecrit(CLE, suite);
      return { ok: true, paiement: rep.paiement, termine: function () { affiche(suite, true); } };
    }, function () {
      return { ok: false, message: 'Le service est momentanément indisponible. Votre préinscription est enregistrée : vous pourrez régler plus tard.' };
    });
  };
  window.roiPreActuelle = function () { return lit(CLE); };
  $$('[data-action="paiePlusTard"]').forEach(function (b) { b.addEventListener('click', function () { affiche(lit(CLE), true); }); });
  $$('[data-action="paieOuvrir"]').forEach(function (b) { b.addEventListener('click', function () { ouvrePaie(lit(CLE), true); }); });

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
    // Le SIREN vient de l'annuaire, dans un champ caché : s'il était mal formé (clé de Luhn), il ne part pas,
    // plutôt que de bloquer le formulaire sur une erreur que la personne ne peut pas corriger.
    if (corps.siren && !/^\d{9}$/.test(corps.siren) || corps.siren && corps.siren.split('').reduce(function (t, c, i) { var n = +c * (i % 2 ? 2 : 1); return t + (n > 9 ? n - 9 : n); }, 0) % 10) { corps.siren = ''; }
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
      if (modePaiement === 'simulation' && paie && pre.etat !== 'paye' && !pre.paiement) { ouvrePaie(pre, true); } else { affiche(pre, true); }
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

  /* Préinscrit sur un autre appareil : la référence et l'e-mail relisent le statut
     (GET /api/dossier, la lecture que fait aussi l'application). Le jeton d'accès à
     l'application n'est pas rendu par cette voie : il n'est remis qu'une fois. */
  function relu(dossier, email) {
    dossier.email = email; dossier.jeton = ''; dossier.compte = dossier.etat !== 'preinscrit';
    ecrit(CLE, dossier);
    return dossier;
  }
  function relit(reference, email) {
    return appel('GET', 'api/dossier?reference=' + encodeURIComponent(reference) + '&email=' + encodeURIComponent(email));
  }
  if (retrouve) {
    $$('[data-action="preRetrouver"]').forEach(function (b) {
      b.addEventListener('click', function () {
        retrouve.hidden = !retrouve.hidden;
        b.setAttribute('aria-expanded', String(!retrouve.hidden));
        if (!retrouve.hidden) {
          if (form.elements.email.value && !retrouve.elements.email.value) { retrouve.elements.email.value = form.elements.email.value; }
          retrouve.elements.reference.focus();
        }
      });
    });
    retrouve.addEventListener('submit', function (e) {
      e.preventDefault();
      var reference = retrouve.elements.reference.value.trim().toUpperCase(), email = retrouve.elements.email.value.trim().toLowerCase();
      var msg = $('.form-msg', retrouve), bouton = $('button[type=submit]', retrouve);
      if (!reference || email.indexOf('@') < 1) { msg.textContent = 'Indiquez votre référence et votre adresse e-mail.'; return; }
      bouton.disabled = true; msg.textContent = '';
      relit(reference, email).then(function (rep) {
        bouton.disabled = false;
        if (!rep.dossier) { msg.textContent = rep._status === 429 ? 'Trop de tentatives. Veuillez réessayer dans une minute.' : 'Aucune préinscription ne correspond à cette référence et à cette adresse.'; return; }
        retrouve.reset();
        affiche(relu(rep.dossier, email), true);
      }).catch(function () { bouton.disabled = false; msg.textContent = 'Le service est momentanément indisponible. Veuillez réessayer dans un instant.'; });
    });
  }

  /* « Ce n'est pas moi » : ce navigateur oublie la préinscription (elle reste enregistrée). */
  $$('[data-action="preOublier"]').forEach(function (b) {
    b.addEventListener('click', function () { ecrit(CLE, null); form.reset(); if (form.elements.siren) { form.elements.siren.value = ''; } erreurs({}); va(1); affiche(null); form.elements.prenom.focus(); });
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
  // Retrouvée sans jeton (autre appareil) : le statut se relit avec la référence et l'e-mail.
  if (connu && !connu.jeton && connu.reference && connu.email) {
    relit(connu.reference, connu.email).then(function (rep) {
      if (rep.dossier) { affiche(relu(rep.dossier, connu.email)); }
    }).catch(function () { /* le dernier statut connu reste affiché */ });
  }
  if (connu && connu.jeton) {
    appel('GET', 'api/onboarding?jeton=' + encodeURIComponent(connu.jeton)).then(function (rep) {
      if (!rep.onboarding) { return; }
      var frais = rep.onboarding;
      frais.jeton = connu.jeton; frais.siren = connu.siren || ''; frais.paiement = connu.paiement || null;
      ecrit(CLE, frais);
      if (paie && !paie.hidden) { return; }
      affiche(frais);
      // Réglé ailleurs (un autre appareil) : le reçu se relit.
      if (!frais.paiement) {
        appel('GET', 'api/paiement?jeton=' + encodeURIComponent(connu.jeton)).then(function (p) {
          if (!p.paiement) { return; }
          frais.paiement = p.paiement; ecrit(CLE, frais); affiche(frais);
        }).catch(function () { /* le statut suffit */ });
      }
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
    // Le règlement est-il proposé ? S'il l'est, le bouton « Régler mon dossard » apparaît.
    modePaiement = rep.paiement || '';
    if (!fait.hidden) { affiche(lit(CLE)); }
    // Connexion unique : les éléments data-sso="avec" / "hors" suivent (voir compte.js).
    d.documentElement.classList.toggle('sso', !!rep.sso);
    try { if (rep.sso) { localStorage.setItem('roi.sso', '1'); } else { localStorage.removeItem('roi.sso'); } } catch (e) { /* privé */ }
  }).catch(function () { /* le texte de la page reste */ });
})();
