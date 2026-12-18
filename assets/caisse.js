/* ==========================================================================
   R.O.I. · RUN ON INVESTMENT · la caisse
   Le règlement du dossard, tel qu'il se présentera une fois le prestataire de
   paiement branché : Apple Pay, Google Pay et PayPal en un geste, ou la carte
   bancaire, avec ses contrôles (numéro, expiration, cryptogramme) et, au
   besoin, la vérification 3-D Secure de la banque.

   Le prestataire est simulé côté serveur (mode test) : rien n'est débité. La
   carte ne quitte jamais ce navigateur : seuls sa marque et ses quatre
   derniers chiffres sont envoyés (window.roiRegler, assets/preinscription.js).

   Cartes d'essai, comme chez les prestataires :
     4242 4242 4242 4242  acceptée
     4000 0025 0000 3155  acceptée après vérification 3-D Secure
     4000 0000 0000 0002  refusée par la banque
     4000 0000 0000 9995  fonds insuffisants
   ========================================================================== */
(function () {
  'use strict';

  var d = document;
  var paie = d.getElementById('pre-paie');
  if (!paie) { return; }

  var MARQUES = { visa: 'Visa', mastercard: 'Mastercard', amex: 'American Express' };
  var MARCHAND = 'R.O.I. · Run On Investment';
  var reduit = window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  var montant = '';

  function $(s, r) { return (r || d).querySelector(s); }
  function el(tag, cls, texte) {
    var e = d.createElement(tag);
    if (cls) { e.className = cls; }
    if (texte != null) { e.textContent = texte; }
    return e;
  }
  function svg(chemin, vb) {
    var s = d.createElementNS('http://www.w3.org/2000/svg', 'svg');
    s.setAttribute('viewBox', vb || '0 0 24 24'); s.setAttribute('aria-hidden', 'true');
    s.innerHTML = chemin; // dessins fixes, écrits ici : aucune donnée extérieure
    return s;
  }
  function attends(ms) { return new Promise(function (ok) { setTimeout(ok, reduit ? Math.min(ms, 300) : ms); }); }
  function euros(n) { return Number(n).toLocaleString('fr-FR', { style: 'currency', currency: 'EUR' }); }
  function pre() { return (window.roiPreActuelle && window.roiPreActuelle()) || {}; }

  /* ---- La carte bancaire ---- */
  var numero = $('#cb-numero'), exp = $('#cb-exp'), cvc = $('#cb-cvc'), nom = $('#cb-nom');
  var logo = $('.cb-marque'), bouton = $('.caisse-payer', paie), message = $('[data-t="paie.msg"]', paie);

  function chiffres(v) { return String(v || '').replace(/\D/g, ''); }
  function marqueDe(n) {
    if (/^4/.test(n)) { return 'visa'; }
    if (/^(5[1-5]|2(2[2-9]|[3-6]\d|7[01]|720))/.test(n)) { return 'mastercard'; }
    if (/^3[47]/.test(n)) { return 'amex'; }
    return '';
  }
  function luhn(n) {
    var somme = 0, double = false;
    for (var i = n.length - 1; i >= 0; i--) {
      var c = +n.charAt(i);
      if (double) { c *= 2; if (c > 9) { c -= 9; } }
      somme += c; double = !double;
    }
    return n.length >= 12 && somme % 10 === 0;
  }
  function formeNumero(n) {
    if (marqueDe(n) === 'amex') { return [n.slice(0, 4), n.slice(4, 10), n.slice(10, 15)].filter(Boolean).join(' '); }
    return n.slice(0, 19).replace(/(\d{4})(?=\d)/g, '$1 ');
  }
  function erreur(champ, texte) {
    var e = d.getElementById(champ.id + '-err');
    if (e) { e.textContent = texte || ''; }
    if (texte) { champ.setAttribute('aria-invalid', 'true'); } else { champ.removeAttribute('aria-invalid'); }
    return !texte;
  }

  numero.addEventListener('input', function () {
    var n = chiffres(numero.value), m = marqueDe(n);
    numero.value = formeNumero(n);
    logo.setAttribute('data-marque', m);
    cvc.maxLength = m === 'amex' ? 4 : 3;
    if (numero.getAttribute('aria-invalid')) { verifieNumero(); }
    var plein = m === 'amex' ? 15 : 16;
    if (n.length === plein && luhn(n)) { exp.focus(); }
  });
  exp.addEventListener('input', function (e) {
    var n = chiffres(exp.value).slice(0, 4);
    if (n.length === 1 && +n > 1) { n = '0' + n; }
    var efface = e.inputType && e.inputType.indexOf('delete') === 0;
    exp.value = n.length >= 2 && !(efface && n.length === 2) ? n.slice(0, 2) + ' / ' + n.slice(2) : n;
    if (exp.getAttribute('aria-invalid')) { verifieExp(); }
    if (n.length === 4 && verifieExp()) { cvc.focus(); }
  });
  cvc.addEventListener('input', function () {
    cvc.value = chiffres(cvc.value).slice(0, cvc.maxLength);
    if (cvc.getAttribute('aria-invalid')) { verifieCvc(); }
  });
  numero.addEventListener('blur', function () { if (numero.value) { verifieNumero(); } });
  exp.addEventListener('blur', function () { if (exp.value) { verifieExp(); } });
  cvc.addEventListener('blur', function () { if (cvc.value) { verifieCvc(); } });

  function verifieNumero() {
    var n = chiffres(numero.value);
    if (!n) { return erreur(numero, 'Saisissez le numéro de votre carte.'); }
    if (!marqueDe(n)) { return erreur(numero, 'Nous acceptons Visa, Mastercard et American Express.'); }
    if (!luhn(n) || n.length < (marqueDe(n) === 'amex' ? 15 : 16)) { return erreur(numero, 'Ce numéro de carte est incomplet ou invalide.'); }
    return erreur(numero, '');
  }
  function verifieExp() {
    var n = chiffres(exp.value), mois = +n.slice(0, 2), an = 2000 + +n.slice(2, 4), now = new Date();
    if (n.length < 4) { return erreur(exp, 'Saisissez la date d\'expiration (MM / AA).'); }
    if (mois < 1 || mois > 12) { return erreur(exp, 'Ce mois n\'existe pas.'); }
    if (an < now.getFullYear() || (an === now.getFullYear() && mois < now.getMonth() + 1)) { return erreur(exp, 'Cette carte a expiré.'); }
    if (an > now.getFullYear() + 20) { return erreur(exp, 'Cette date est trop lointaine.'); }
    return erreur(exp, '');
  }
  function verifieCvc() {
    var attendu = marqueDe(chiffres(numero.value)) === 'amex' ? 4 : 3;
    if (chiffres(cvc.value).length !== attendu) { return erreur(cvc, 'Le cryptogramme compte ' + attendu + ' chiffres, au dos de la carte.'); }
    return erreur(cvc, '');
  }
  function verifieNom() {
    if (nom.value.trim().length < 2) { return erreur(nom, 'Indiquez le nom inscrit sur la carte.'); }
    return erreur(nom, '');
  }

  function occupe(oui, libelle) {
    bouton.disabled = oui;
    bouton.setAttribute('aria-busy', oui ? 'true' : 'false');
    bouton.classList.toggle('en-cours', oui);
    var l = $('[data-t="paie.libelle"]', bouton);
    if (l) { l.textContent = libelle || ('Payer ' + montant); }
    [].forEach.call(paie.querySelectorAll('.pay'), function (b) { b.disabled = oui; });
  }

  paie.addEventListener('submit', function (e) {
    e.preventDefault();
    if (bouton.disabled) { return; }
    message.textContent = '';
    var ok = [verifieNumero(), verifieExp(), verifieCvc(), verifieNom()];
    var premier = [numero, exp, cvc, nom][ok.indexOf(false)];
    if (premier) { premier.focus(); return; }
    var n = chiffres(numero.value), carte = { marque: marqueDe(n), fin: n.slice(-4) };
    occupe(true, 'Traitement…');
    var etape = /3155$|3184$/.test(n) ? troisDS() : Promise.resolve(true);
    etape.then(function (accorde) {
      if (!accorde) { occupe(false); message.textContent = 'Authentification annulée : aucun montant n\'a été débité.'; return null; }
      return Promise.all([window.roiRegler('carte', carte), attends(1100)]).then(function (r) { return r[0]; });
    }).then(function (rep) {
      if (!rep) { return; }
      if (!rep.ok) { occupe(false); message.textContent = rep.message; if (rep.refus) { numero.focus(); } return; }
      [numero, exp, cvc].forEach(function (c) { c.value = ''; });
      bouton.classList.add('reussi');
      var l = $('[data-t="paie.libelle"]', bouton); if (l) { l.textContent = 'Paiement accepté'; }
      return attends(900).then(function () { bouton.classList.remove('reussi'); occupe(false); rep.termine(); });
    });
  });

  /* ---- Les feuilles : portefeuilles et 3-D Secure ----
     Une boîte de dialogue native (<dialog>) : le focus y reste, Échap ferme. */
  var feuille = null;
  function ouvreFeuille(cls, etiquette) {
    fermeFeuille();
    feuille = el('dialog', 'feuille ' + cls);
    feuille.setAttribute('aria-label', etiquette);
    feuille.addEventListener('cancel', function (e) { if (feuille.classList.contains('verrou')) { e.preventDefault(); } });
    feuille.addEventListener('click', function (e) { if (e.target === feuille && !feuille.classList.contains('verrou')) { feuille.close(); } });
    d.body.appendChild(feuille);
    return feuille;
  }
  function fermeFeuille() {
    if (feuille) { var f = feuille; feuille = null; if (f.open) { f.close(); } f.remove(); }
  }
  function montre(f) {
    if (f.showModal) { f.showModal(); } else { f.setAttribute('open', ''); }
    d.documentElement.classList.add('feuille-ouverte');
    f.addEventListener('close', function () { d.documentElement.classList.remove('feuille-ouverte'); setTimeout(function () { if (f.parentNode) { f.remove(); } }, 400); }, { once: true });
  }
  function ligne(intitule, valeur, sous, icone) {
    var l = el('div', 'feuille-ligne');
    var g = el('span', 'feuille-intitule', intitule);
    var v = el('span', 'feuille-valeur');
    if (icone) { v.appendChild(icone); }
    var t = el('span', 'feuille-texte');
    t.appendChild(el('b', '', valeur));
    if (sous) { t.appendChild(el('span', '', sous)); }
    v.appendChild(t);
    l.appendChild(g); l.appendChild(v);
    return l;
  }
  function miniCarte() { var c = el('span', 'mini-carte'); c.appendChild(el('i')); return c; }

  var APPLE = '<path fill="currentColor" d="M12.152 6.896c-.948 0-2.415-1.078-3.96-1.04-2.04.027-3.91 1.183-4.961 3.014-2.117 3.675-.546 9.103 1.519 12.09 1.013 1.454 2.208 3.09 3.792 3.039 1.52-.065 2.09-.987 3.935-.987 1.831 0 2.35.987 3.96.948 1.637-.026 2.676-1.48 3.676-2.948 1.156-1.688 1.636-3.325 1.662-3.415-.039-.013-3.182-1.221-3.22-4.857-.026-3.04 2.48-4.494 2.597-4.559-1.429-2.09-3.623-2.324-4.39-2.376-2-.156-3.675 1.09-4.61 1.09zM15.53 3.83c.843-1.012 1.4-2.427 1.245-3.83-1.207.052-2.662.805-3.532 1.818-.78.896-1.454 2.338-1.273 3.714 1.338.104 2.715-.688 3.559-1.701"/>';
  var G = '<path fill="#4285F4" d="M23.49 12.27c0-.79-.07-1.54-.19-2.27H12v4.51h6.47c-.29 1.48-1.14 2.73-2.4 3.58v3h3.86c2.26-2.09 3.56-5.17 3.56-8.82z"/><path fill="#34A853" d="M12 24c3.24 0 5.95-1.08 7.93-2.91l-3.86-3c-1.08.72-2.45 1.16-4.07 1.16-3.13 0-5.78-2.11-6.73-4.96H1.29v3.09C3.26 21.3 7.31 24 12 24z"/><path fill="#FBBC05" d="M5.27 14.29c-.25-.72-.38-1.49-.38-2.29s.14-1.57.38-2.29V6.62H1.29C.47 8.24 0 10.06 0 12s.47 3.76 1.29 5.38l3.98-3.09z"/><path fill="#EA4335" d="M12 4.75c1.77 0 3.35.61 4.6 1.8l3.42-3.42C17.95 1.19 15.24 0 12 0 7.31 0 3.26 2.7 1.29 6.62l3.98 3.09c.95-2.85 3.6-4.96 6.73-4.96z"/>';
  var FACE = '<g fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"><path d="M3 8V5a2 2 0 0 1 2-2h3M16 3h3a2 2 0 0 1 2 2v3M21 16v3a2 2 0 0 1-2 2h-3M8 21H5a2 2 0 0 1-2-2v-3"/><path d="M8.5 9v1.5M15.5 9v1.5M12 9v4h-1M9 16c1.7 1.3 4.3 1.3 6 0"/></g>';
  var COCHE = '<path fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" d="M5 12.5l4.5 4.5L19 7.5"/>';

  /* L'issue, commune aux trois portefeuilles : on paie, puis on dit. */
  function regle(moyen, f, zone, attente) {
    f.classList.add('verrou');
    zone.replaceChildren(el('span', 'feuille-roue'), el('span', 'feuille-etat', attente || 'Traitement…'));
    return Promise.all([window.roiRegler(moyen), attends(1400)]).then(function (r) {
      var rep = r[0];
      f.classList.remove('verrou');
      if (!rep.ok) {
        zone.replaceChildren(el('span', 'feuille-erreur', rep.message));
        var re = el('button', 'feuille-bouton feuille-bouton-second', 'Fermer');
        re.type = 'button'; re.addEventListener('click', function () { f.close(); });
        zone.appendChild(re); re.focus();
        return;
      }
      var coche = el('span', 'feuille-coche'); coche.appendChild(svg(COCHE));
      zone.replaceChildren(coche, el('span', 'feuille-etat', 'Terminé'));
      return attends(1100).then(function () { f.close(); rep.termine(); });
    });
  }

  function apple() {
    var p = pre(), f = ouvreFeuille('feuille-apple', 'Apple Pay');
    var tete = el('div', 'feuille-tete');
    var marque = el('span', 'feuille-marque'); marque.appendChild(svg(APPLE)); marque.appendChild(el('span', '', 'Pay'));
    var annule = el('button', 'feuille-annuler', 'Annuler'); annule.type = 'button';
    annule.addEventListener('click', function () { f.close(); });
    tete.appendChild(marque); tete.appendChild(el('span', 'feuille-test', 'Test')); tete.appendChild(annule);
    f.appendChild(tete);
    f.appendChild(ligne('Carte', 'Visa •••• 4242', 'Carte de test', miniCarte()));
    f.appendChild(ligne('Contact', p.email || 'Votre e-mail', [p.prenom, p.nom].filter(Boolean).join(' ')));
    var total = el('div', 'feuille-total');
    total.appendChild(el('span', '', 'Payer ' + MARCHAND));
    total.appendChild(el('b', '', montant));
    f.appendChild(total);
    var zone = el('div', 'feuille-pied');
    var go = el('button', 'feuille-bouton feuille-bouton-apple'); go.type = 'button';
    go.appendChild(svg(FACE)); go.appendChild(el('span', '', 'Payer avec Face ID'));
    go.addEventListener('click', function () {
      f.classList.add('verrou');
      var face = el('span', 'feuille-face'); face.appendChild(svg(FACE));
      zone.replaceChildren(face, el('span', 'feuille-etat', 'Face ID'));
      attends(1000).then(function () { regle('applepay', f, zone, 'Paiement…'); });
    });
    zone.appendChild(go);
    zone.appendChild(el('span', 'feuille-indice', 'Confirmez avec le bouton latéral'));
    f.appendChild(zone);
    montre(f); go.focus();
  }

  function google() {
    var p = pre(), f = ouvreFeuille('feuille-google', 'Google Pay');
    var tete = el('div', 'feuille-tete');
    var marque = el('span', 'feuille-marque'); marque.appendChild(svg(G)); marque.appendChild(el('span', '', 'Pay'));
    tete.appendChild(marque); tete.appendChild(el('span', 'feuille-test', 'Test'));
    tete.appendChild(el('span', 'feuille-compte', p.email || ''));
    f.appendChild(tete);
    f.appendChild(el('p', 'feuille-marchand', MARCHAND));
    f.appendChild(ligne('Mode de paiement', 'Visa •••• 4242', 'Carte de test', miniCarte()));
    var total = el('div', 'feuille-total');
    total.appendChild(el('span', '', 'Total'));
    total.appendChild(el('b', '', montant));
    f.appendChild(total);
    var zone = el('div', 'feuille-pied');
    var go = el('button', 'feuille-bouton feuille-bouton-google', 'Continuer'); go.type = 'button';
    go.addEventListener('click', function () { regle('googlepay', f, zone); });
    var non = el('button', 'feuille-bouton feuille-bouton-second', 'Annuler'); non.type = 'button';
    non.addEventListener('click', function () { f.close(); });
    zone.appendChild(go); zone.appendChild(non);
    f.appendChild(zone);
    montre(f); go.focus();
  }

  function paypal() {
    var p = pre(), f = ouvreFeuille('feuille-paypal', 'PayPal');
    var tete = el('div', 'feuille-tete');
    var marque = el('span', 'feuille-marque pp'); marque.appendChild(el('span', 'pp-pay', 'Pay')); marque.appendChild(el('span', 'pp-pal', 'Pal'));
    var annule = el('button', 'feuille-annuler', 'Annuler'); annule.type = 'button';
    annule.addEventListener('click', function () { f.close(); });
    tete.appendChild(marque); tete.appendChild(el('span', 'feuille-test', 'Sandbox')); tete.appendChild(annule);
    f.appendChild(tete);
    f.appendChild(el('p', 'feuille-bonjour', 'Bonjour' + (p.prenom ? ' ' + p.prenom : '') + ','));
    f.appendChild(ligne('Payer avec', 'Solde PayPal', p.email || '', null));
    f.appendChild(ligne('Bénéficiaire', MARCHAND, 'Marchand vérifié', null));
    var total = el('div', 'feuille-total');
    total.appendChild(el('span', '', 'Total'));
    total.appendChild(el('b', '', montant));
    f.appendChild(total);
    var zone = el('div', 'feuille-pied');
    var go = el('button', 'feuille-bouton feuille-bouton-paypal', 'Payer maintenant'); go.type = 'button';
    go.addEventListener('click', function () { regle('paypal', f, zone); });
    zone.appendChild(go);
    zone.appendChild(el('span', 'feuille-indice', 'Vous serez ramené sur runoninvestment.com.'));
    f.appendChild(zone);
    montre(f); go.focus();
  }

  /* La vérification 3-D Secure : la banque demande de confirmer. */
  function troisDS() {
    return new Promise(function (resoudre) {
      var f = ouvreFeuille('feuille-3ds', 'Vérification de votre banque');
      var fini = false;
      function issue(oui) { if (fini) { return; } fini = true; f.close(); resoudre(oui); }
      f.addEventListener('close', function () { issue(false); });
      var tete = el('div', 'feuille-tete');
      tete.appendChild(el('span', 'feuille-marque banque', 'Votre banque'));
      tete.appendChild(el('span', 'feuille-test', '3-D Secure'));
      f.appendChild(tete);
      f.appendChild(el('p', 'feuille-bonjour', 'Confirmez ce paiement'));
      f.appendChild(el('p', 'feuille-texte-long', 'Pour votre sécurité, votre banque vous demande de valider ce paiement de ' + montant + ' à ' + MARCHAND + '. Une notification a été envoyée à votre application bancaire.'));
      var zone = el('div', 'feuille-pied');
      var oui = el('button', 'feuille-bouton feuille-bouton-banque', 'J\'ai validé dans mon application'); oui.type = 'button';
      oui.addEventListener('click', function () {
        f.classList.add('verrou');
        zone.replaceChildren(el('span', 'feuille-roue'), el('span', 'feuille-etat', 'Vérification…'));
        attends(1200).then(function () { f.classList.remove('verrou'); issue(true); });
      });
      var non = el('button', 'feuille-bouton feuille-bouton-second', 'Annuler le paiement'); non.type = 'button';
      non.addEventListener('click', function () { issue(false); });
      zone.appendChild(oui); zone.appendChild(non);
      f.appendChild(zone);
      montre(f); oui.focus();
    });
  }

  var OUVRE = { applepay: apple, googlepay: google, paypal: paypal };
  [].forEach.call(paie.querySelectorAll('[data-portefeuille]'), function (b) {
    b.addEventListener('click', function () { message.textContent = ''; OUVRE[b.getAttribute('data-portefeuille')](); });
  });

  window.roiCaisse = {
    prepare: function (p) {
      montant = p && p.vague ? euros(p.vague.prix) : '';
      [numero, exp, cvc].forEach(function (c) { c.value = ''; erreur(c, ''); });
      erreur(nom, '');
      if (!nom.value && p) { nom.value = [p.prenom, p.nom].filter(Boolean).join(' ').toUpperCase(); }
      logo.setAttribute('data-marque', '');
      occupe(false);
    }
  };
  // La préinscription a pu ouvrir la caisse avant que ce script soit chargé.
  if (!paie.hidden) { window.roiCaisse.prepare(pre()); }
})();
