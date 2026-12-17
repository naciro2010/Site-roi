/* ==========================================================================
   R.O.I. · RUN ON INVESTMENT · le retrait des dossards
   Un poste lit le code d'un billet (douchette, caméra, ou saisie du numéro de
   dossard), vérifie la pièce d'identité, puis remet le dossard. Parle à
   /api/controle sous le jeton des postes (Authorization: Bearer), gardé le
   temps de l'onglet.

   Deux temps, toujours : « Vérifier » ne retire rien ; « Remettre le dossard »
   ne réussit qu'une fois, même si deux postes lisent le même billet.
   ========================================================================== */
(function () {
  'use strict';

  var CLE = 'roi.controle', CLE_POSTE = 'roi.poste';
  var jeton = '';
  try { jeton = sessionStorage.getItem(CLE) || ''; } catch (e) { /* privé */ }

  function $(s) { return document.querySelector(s); }
  function pose(nom, valeur) { [].forEach.call(document.querySelectorAll('[data-t="' + nom + '"]'), function (el) { el.textContent = valeur == null ? '' : valeur; }); }
  function cree(balise, texte) { var e = document.createElement(balise); if (texte != null) { e.textContent = texte; } return e; }
  function vide(e) { while (e.firstChild) { e.removeChild(e.firstChild); } }

  function appel(methode, corps) {
    return fetch('/api/controle', {
      method: methode,
      headers: corps ? { 'Content-Type': 'application/json', Authorization: 'Bearer ' + jeton } : { Authorization: 'Bearer ' + jeton },
      body: corps ? JSON.stringify(corps) : undefined
    }).then(function (r) { return r.json().then(function (j) { j._status = r.status; return j; }); });
  }

  var porte = $('#porte'), poste = $('#poste'), form = $('#f-lecture'), champ = $('#code'), verdict = $('#verdict');
  var remettre = $('#remettre'), dernier = null;
  var TITRES = {
    valable: 'Billet valable', retire: 'Dossard remis', deja_retire: 'Déjà retiré', annule: 'Billet annulé', remplace: 'Billet remplacé',
    cede: 'Dossard cédé', incomplet: 'Dossier incomplet', perime: 'Code périmé', invalide: 'Code invalide', inconnu: 'Billet inconnu'
  };

  function compteurs(etat) { pose('retires', etat.retires || 0); pose('enCours', etat.enCours || 0); }
  function ouvre() {
    return appel('GET').then(function (etat) {
      if (etat._status !== 200) { throw new Error('refus'); }
      try { sessionStorage.setItem(CLE, jeton); } catch (e) { /* privé */ }
      porte.hidden = true; poste.hidden = false; $('#sortir').hidden = false;
      compteurs(etat);
      champ.focus();
    });
  }
  $('#f-porte').addEventListener('submit', function (e) {
    e.preventDefault();
    jeton = $('#jeton').value.trim();
    ouvre().catch(function () { $('#f-porte .form-msg').textContent = 'Jeton refusé.'; });
  });
  $('#sortir').addEventListener('click', function () {
    try { sessionStorage.removeItem(CLE); } catch (e) { /* privé */ }
    location.reload();
  });
  try { $('#nom-poste').value = localStorage.getItem(CLE_POSTE) || ''; } catch (e) { /* privé */ }
  $('#nom-poste').addEventListener('change', function () { try { localStorage.setItem(CLE_POSTE, $('#nom-poste').value); } catch (e) { /* privé */ } });
  if (jeton) { ouvre().catch(function () { jeton = ''; }); }

  /* ---- Lire un billet ---- */
  function lit(saisie, retrait) {
    saisie = String(saisie || '').trim();
    if (!saisie) { champ.focus(); return; }
    // Un nombre seul est un numéro de dossard ; tout le reste est un code de billet.
    var corps = /^\d{1,6}$/.test(saisie) ? { numero: saisie } : { code: saisie };
    corps.poste = $('#nom-poste').value.trim();
    corps.retrait = !!retrait;
    appel('POST', corps).then(function (rep) {
      if (rep._status !== 200) { affiche({ resultat: 'invalide', message: rep.erreur || 'Le contrôle n\'a pas abouti.' }, saisie); return; }
      affiche(rep, saisie);
      if (rep.resultat === 'retire') { appel('GET').then(compteurs).catch(function () { /* au prochain billet */ }); }
    }).catch(function () {
      affiche({ resultat: 'invalide', message: 'Pas de réponse du serveur. Vérifiez la connexion, puis relisez le billet : rien n\'a été retiré.' }, saisie);
    });
  }

  function affiche(rep, saisie) {
    dernier = saisie;
    verdict.hidden = false;
    verdict.classList.toggle('ok', !!rep.ok);
    pose('v.etat', rep.ok ? '✓ ' + TITRES[rep.resultat] : '✕ ' + (TITRES[rep.resultat] || 'Refusé'));
    var t = rep.titulaire, b = rep.billet;
    pose('v.titre', b ? 'Nº ' + b.numero + (t ? ' · ' + t.prenom + ' ' + t.nom : '') : TITRES[rep.resultat] || 'Refusé');
    pose('v.message', rep.message);
    var fiche = $('#v-fiche'); vide(fiche);
    var ligne = function (titre, valeur) { if (!valeur) { return; } var d = cree('div'); d.appendChild(cree('dt', titre)); d.appendChild(cree('dd', valeur)); fiche.appendChild(d); };
    if (b) { ligne('Distance', b.distance + ' km'); ligne('Dossier', b.reference); }
    if (t) { ligne('Fonction', [t.fonction, t.entreprise].filter(Boolean).join(', ')); ligne('Formule', t.formule); }
    var alertes = $('#v-alertes'); vide(alertes);
    (rep.alertes || []).forEach(function (a) { alertes.appendChild(cree('li', '⚠ ' + a)); });
    remettre.hidden = rep.resultat !== 'valable';
    champ.value = '';
    verdict.focus();
    if (navigator.vibrate) { navigator.vibrate(rep.ok ? 60 : [120, 60, 120]); }
  }

  form.addEventListener('submit', function (e) { e.preventDefault(); lit(champ.value, false); });
  remettre.addEventListener('click', function () { remettre.hidden = true; lit(dernier, true); });
  $('#suivant').addEventListener('click', function () { verdict.hidden = true; champ.focus(); });

  /* ---- La caméra, là où le navigateur sait lire un QR ---- */
  var video = $('#video'), bCamera = $('#camera'), flux = null;
  if ('BarcodeDetector' in window && navigator.mediaDevices) {
    bCamera.hidden = false;
    bCamera.addEventListener('click', function () {
      if (flux) { arrete(); return; }
      navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' } }).then(function (s) {
        flux = s; video.srcObject = s; video.hidden = false; video.play();
        bCamera.firstElementChild.textContent = 'Arrêter la caméra';
        var detecteur = new window.BarcodeDetector({ formats: ['qr_code'] }), vu = '';
        var regarde = function () {
          if (!flux) { return; }
          detecteur.detect(video).then(function (codes) {
            var code = codes[0] && codes[0].rawValue;
            // Le même billet resté devant l'objectif n'est lu qu'une fois.
            if (code && code !== vu) { vu = code; lit(code, false); setTimeout(function () { vu = ''; }, 4000); }
          }).catch(function () { /* image suivante */ }).then(function () { setTimeout(regarde, 250); });
        };
        regarde();
      }).catch(function () { $('#code-aide').textContent = 'La caméra n\'est pas accessible : saisissez le code ou le numéro de dossard.'; });
    });
  }
  function arrete() {
    flux.getTracks().forEach(function (p) { p.stop(); });
    flux = null; video.hidden = true; bCamera.firstElementChild.textContent = 'Lire avec la caméra';
  }
})();
