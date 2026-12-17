/* ==========================================================================
   R.O.I. · RUN ON INVESTMENT · l'administration
   Instruire les dossiers (pièces, décision), enregistrer les règlements, suivre
   les billets. Parle à /api/admin/… sous le jeton d'administration
   (Authorization: Bearer), gardé le temps de l'onglet (sessionStorage) et
   jamais ailleurs. Rien n'est composé en HTML à partir d'une saisie.
   ========================================================================== */
(function () {
  'use strict';

  var CLE = 'roi.admin';
  var jeton = '';
  try { jeton = sessionStorage.getItem(CLE) || ''; } catch (e) { /* privé */ }

  function $(s, r) { return (r || document).querySelector(s); }
  function $$(s, r) { return [].slice.call((r || document).querySelectorAll(s)); }
  function pose(nom, valeur) { $$('[data-t="' + nom + '"]').forEach(function (el) { el.textContent = valeur == null ? '' : valeur; }); }
  function cree(balise, classe, texte) { var e = document.createElement(balise); if (classe) { e.className = classe; } if (texte != null) { e.textContent = texte; } return e; }
  function vide(e) { while (e.firstChild) { e.removeChild(e.firstChild); } }
  function quand(iso) { try { return new Date(iso).toLocaleString('fr-FR', { day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit' }); } catch (e) { return ''; } }
  function euros(centimes) { return (centimes / 100).toLocaleString('fr-FR', { style: 'currency', currency: 'EUR' }); }

  var ETATS = { preinscrit: 'Préinscrit', demande: 'Pièce attendue', justificatif: 'À valider', valide: 'Validé', paye: 'Réglé', refuse: 'Non retenu' };
  var BILLETS = { emis: 'Émis', retire: 'Retiré', annule: 'Annulé', remplace: 'Remplacé', cede: 'Cédé' };
  var PIECES = { kbis: 'Extrait Kbis', sirene: 'Avis SIRENE', attestation: 'Attestation', autre: 'Autre pièce' };
  var DETAILS = [
    ['E-mail', 'email'], ['Téléphone', 'telephone'], ['Naissance', 'naissance'], ['Catégorie', 'genre'], ['Nationalité', 'nationalite'],
    ['Adresse', 'adresse'], ['Code postal', 'codePostal'], ['Ville', 'ville'], ['Pays', 'pays'], ['Profil', 'profil'], ['Secteur', 'secteur'],
    ['LinkedIn', 'linkedin'], ['Justificatif', 'voie'], ['SIREN', 'siren'], ['Répertoire', 'entrepriseVerifiee'], ['Objectif', 'objectif'], ['Distance', 'distance'], ['Formule', 'formule'],
    ['Urgence', 'urgenceNom'], ['Tél. urgence', 'urgenceTel'], ['Médical', 'santeType'], ['Nº médical', 'santeNumero'], ['Régime', 'regime'],
    ['Facturation', 'factNom'], ['Adresse fact.', 'factAdresse'], ['TVA', 'factTva']
  ];

  function appel(methode, chemin, corps) {
    return fetch(chemin, {
      method: methode,
      headers: corps ? { 'Content-Type': 'application/json', Authorization: 'Bearer ' + jeton } : { Authorization: 'Bearer ' + jeton },
      body: corps ? JSON.stringify(corps) : undefined
    });
  }
  function json(methode, chemin, corps) {
    return appel(methode, chemin, corps).then(function (r) { return r.json().then(function (j) { j._status = r.status; return j; }); });
  }

  var porte = $('#porte'), tableau = $('#tableau'), sortir = $('#sortir');
  var dossiers = [], courant = null;

  /* ---- La porte ---- */
  function ouvre() {
    return json('GET', '/api/admin/dossiers').then(function (rep) {
      if (rep._status !== 200) { throw new Error('refus'); }
      try { sessionStorage.setItem(CLE, jeton); } catch (e) { /* privé */ }
      porte.hidden = true; tableau.hidden = false; sortir.hidden = false;
      dossiers = rep.dossiers;
      compteurs(rep.parEtat);
      liste();
    });
  }
  $('#f-porte').addEventListener('submit', function (e) {
    e.preventDefault();
    jeton = $('#jeton').value.trim();
    ouvre().catch(function () { $('#f-porte .form-msg').textContent = 'Jeton refusé.'; });
  });
  sortir.addEventListener('click', function () {
    try { sessionStorage.removeItem(CLE); } catch (e) { /* privé */ }
    location.reload();
  });
  if (jeton) { ouvre().catch(function () { jeton = ''; }); }

  /* ---- Les compteurs ---- */
  function compteurs(parEtat) {
    var dl = $('#compteurs'); vide(dl);
    var ajoute = function (titre, valeur) { var d = cree('div'); d.appendChild(cree('dt', '', titre)); d.appendChild(cree('dd', '', valeur)); dl.appendChild(d); };
    ['justificatif', 'demande', 'valide', 'paye', 'preinscrit'].forEach(function (k) { ajoute(ETATS[k], (parEtat && parEtat[k]) || 0); });
    json('GET', '/api/admin/billets').then(function (b) {
      ajoute('Dossards remis', b.retires || 0);
      ajoute('Places restantes', b.restants == null ? '∞' : b.restants);
    });
  }

  /* ---- La liste ---- */
  function liste() {
    var etat = $('#filtre-etat').value, q = $('#filtre-texte').value.trim().toLowerCase(), ul = $('#liste');
    var vus = dossiers.filter(function (d) {
      if (etat && d.etat !== etat) { return false; }
      return !q || [d.reference, d.prenom, d.nom, d.email, d.entreprise, d.dossard].join(' ').toLowerCase().indexOf(q) >= 0;
    });
    vide(ul);
    $('#liste-compte').textContent = vus.length + ' dossier' + (vus.length > 1 ? 's' : '');
    vus.slice(0, 300).forEach(function (d) {
      var li = cree('li'), b = cree('button'); b.type = 'button';
      var qui = cree('span');
      qui.appendChild(cree('b', 'bloc-ligne', d.prenom + ' ' + d.nom));
      qui.appendChild(document.createTextNode(d.reference + ' · ' + d.fonction + ', ' + d.entreprise));
      b.appendChild(qui);
      b.appendChild(cree('span', 'pastille' + (d.etat === 'paye' ? ' ok' : ''), d.dossard ? 'Nº ' + d.dossard : ETATS[d.etat] || d.etat));
      if (courant === d.reference) { b.setAttribute('aria-current', 'true'); }
      b.addEventListener('click', function () { charge(d.reference); });
      li.appendChild(b); ul.appendChild(li);
    });
  }
  $('#filtre-etat').addEventListener('change', liste);
  $('#filtre-texte').addEventListener('input', liste);

  /* ---- La fiche ---- */
  function dit(message) { $('#fiche-msg').textContent = message || ''; }
  function charge(reference) {
    courant = reference;
    json('GET', '/api/admin/dossiers/' + encodeURIComponent(reference)).then(function (f) { if (f._status === 200) { fiche(f); liste(); } });
  }
  // Après une action : la fiche rendue par le serveur, et la ligne de la liste mise à jour.
  function suite(rep) {
    if (rep._status >= 400) { dit(rep.erreur || 'Action refusée.'); return; }
    var f = rep.compte ? rep : rep.dossier;
    if (!f) { return; }
    fiche(f);
    var billet = (f.billets || []).filter(function (b) { return b.etat === 'emis' || b.etat === 'retire'; })[0];
    dossiers.forEach(function (d) { if (d.reference === f.compte.reference) { d.etat = f.compte.etat; d.dossard = billet ? String(billet.numero) : ''; } });
    liste();
  }

  function fiche(f) {
    var c = f.compte, d = f.dossier, zone = $('#fiche');
    zone.hidden = false; dit('');
    pose('f.reference', c.reference);
    pose('f.etat', (ETATS[c.etat] || c.etat) + ' · complet à ' + d.completude.pourcent + ' %' + (f.invite ? ' · sur invitation' : ''));
    pose('f.nom', c.prenom + ' ' + c.nom);
    pose('f.metier', c.fonction + ', ' + c.entreprise + ' · tarif garanti ' + c.vague.prix + ' € (' + c.vague.nom + ')');
    $('#decisions').hidden = c.etat === 'preinscrit' || c.etat === 'paye';
    $$('#decisions [data-decision]').forEach(function (b) { b.hidden = b.getAttribute('data-decision') === 'valide' && c.etat === 'valide'; });

    // Les pièces : le fichier se lit sous le jeton, jamais par une adresse qu'on pourrait transmettre.
    var pieces = $('#f-pieces'); vide(pieces);
    if (!d.pieces.length) { pieces.appendChild(cree('li', '', f.invite ? 'Aucune pièce : venu sur invitation d\'un membre.' : 'Aucune pièce déposée.')); }
    d.pieces.forEach(function (p) {
      var li = cree('li'), nom = cree('span');
      nom.appendChild(cree('b', 'bloc-ligne', (PIECES[p.type] || p.type) + ' · ' + p.etat + (p.supprimee ? ' · fichier supprimé' : '')));
      nom.appendChild(document.createTextNode(p.nom + ' · ' + quand(p.deposeeLe) + (p.motif ? ' · ' + p.motif : '')));
      li.appendChild(nom);
      var actions = cree('span', 'gap-3 flex ai-centre');
      var bouton = function (texte, action) { var b = cree('button', 'btn-lien', texte); b.type = 'button'; b.addEventListener('click', action); actions.appendChild(b); };
      if (!p.supprimee) {
        bouton('Ouvrir', function () {
          appel('GET', '/api/admin/pieces/' + p.id).then(function (r) { return r.ok ? r.blob() : Promise.reject(); }).then(function (blob) {
            var adresse = URL.createObjectURL(blob);
            window.open(adresse, '_blank', 'noopener');
            setTimeout(function () { URL.revokeObjectURL(adresse); }, 60000);
          }).catch(function () { dit('La pièce n\'a pas pu être ouverte.'); });
        });
        if (p.etat !== 'acceptee') { bouton('Accepter', function () { json('POST', '/api/admin/pieces/' + p.id, { decision: 'acceptee' }).then(suite); }); }
        if (p.etat !== 'refusee') {
          bouton('Refuser', function () {
            var motif = window.prompt('Motif du refus (le titulaire le lit dans son espace) :');
            if (motif) { json('POST', '/api/admin/pieces/' + p.id, { decision: 'refusee', motif: motif }).then(suite); }
          });
        }
      }
      li.appendChild(actions); pieces.appendChild(li);
    });

    // Le règlement : seulement pour un dossier validé.
    $('#reglement').hidden = c.etat !== 'valide';
    var fp = $('#f-paiement');
    fp.elements.montant.value = c.vague.prix;
    fp.elements.cle.value = '';

    var billets = $('#f-billets'); vide(billets);
    if (!f.billets.length) { billets.appendChild(cree('li', '', 'Aucun billet émis.')); }
    f.billets.forEach(function (b) {
      var li = cree('li'), nom = cree('span');
      nom.appendChild(cree('b', 'bloc-ligne', 'Dossard nº ' + b.numero + ' · ' + b.distance + ' km · ' + (BILLETS[b.etat] || b.etat)));
      nom.appendChild(document.createTextNode('Émis le ' + quand(b.emisLe) + (b.retireLe ? ' · retiré le ' + quand(b.retireLe) + (b.retirePoste ? ' (' + b.retirePoste + ')' : '') : '') + (b.motif ? ' · ' + b.motif : '')));
      li.appendChild(nom);
      if (b.etat === 'emis') {
        var actions = cree('span', 'gap-3 flex ai-centre');
        var autre = b.distance === '10' ? '5' : '10';
        var changer = cree('button', 'btn-lien', 'Passer au ' + autre + ' km'); changer.type = 'button';
        changer.addEventListener('click', function () {
          if (window.confirm('Passer au ' + autre + ' km ? Un nouveau numéro de dossard est attribué ; l\'ancien billet est clos.')) {
            json('POST', '/api/admin/billets/' + b.numero + '/distance', { distance: autre }).then(suite);
          }
        });
        var annuler = cree('button', 'btn-lien', 'Annuler'); annuler.type = 'button';
        annuler.addEventListener('click', function () {
          var motif = window.prompt('Motif de l\'annulation :');
          if (!motif) { return; }
          json('POST', '/api/admin/billets/' + b.numero + '/annulation', { motif: motif, rembourse: window.confirm('Le règlement est-il remboursé ?') }).then(suite);
        });
        actions.appendChild(changer); actions.appendChild(annuler); li.appendChild(actions);
      }
      billets.appendChild(li);
    });
    d.paiements.forEach(function (p) {
      billets.appendChild(cree('li', '', 'Règlement : ' + euros(p.montant) + ' · ' + p.moyen + ' · ' + quand(p.le) + (p.etat === 'rembourse' ? ' · remboursé' : '')));
    });

    var details = $('#f-details'); vide(details);
    DETAILS.forEach(function (paire) {
      var v = c[paire[1]] != null ? c[paire[1]] : c.details[paire[1]];
      if (!v) { return; }
      var ligne = cree('div', 'fiche-ligne');
      ligne.appendChild(cree('dt', 'fiche-dt', paire[0])); ligne.appendChild(cree('dd', 'fiche-dd coupe', v));
      details.appendChild(ligne);
    });
    if (d.decisionMotif) {
      var l = cree('div', 'fiche-ligne'); l.appendChild(cree('dt', 'fiche-dt', 'Réponse')); l.appendChild(cree('dd', 'fiche-dd', d.decisionMotif)); details.appendChild(l);
    }

    var journal = $('#f-journal'); vide(journal);
    d.historique.forEach(function (h) {
      var li = cree('li');
      li.appendChild(cree('time', '', quand(h.le) + ' · ' + h.acteur));
      li.appendChild(cree('b', 'gras', h.type.replace(/_/g, ' ')));
      if (h.detail) { li.appendChild(document.createTextNode(' · ' + h.detail)); }
      journal.appendChild(li);
    });
  }

  $$('#decisions [data-decision]').forEach(function (b) {
    b.addEventListener('click', function () {
      var decision = b.getAttribute('data-decision'), corps = { decision: decision };
      if (decision !== 'valide') {
        corps.motif = window.prompt(decision === 'refuse' ? 'Motif (le titulaire le lit dans son espace) :' : 'Ce qu\'il manque au dossier (le titulaire le lit dans son espace) :');
        if (!corps.motif) { return; }
      }
      json('POST', '/api/admin/dossiers/' + encodeURIComponent(courant) + '/decision', corps).then(suite);
    });
  });

  $('#f-paiement').addEventListener('submit', function (e) {
    e.preventDefault();
    var f = e.target, bouton = $('button[type=submit]', f);
    if (!f.elements.cle.value.trim()) { dit('La référence du règlement est attendue.'); f.elements.cle.focus(); return; }
    bouton.disabled = true;
    json('POST', '/api/admin/dossiers/' + encodeURIComponent(courant) + '/paiement', {
      moyen: f.elements.moyen.value, montant: f.elements.montant.value, cle: f.elements.cle.value.trim()
    }).then(function (rep) { bouton.disabled = false; suite(rep); }).catch(function () { bouton.disabled = false; dit('Le service n\'a pas répondu : rien n\'est perdu, renvoyez la même référence.'); });
  });

  /* ---- Les exports : le fichier se télécharge sous le jeton ---- */
  $$('[data-export]').forEach(function (b) {
    b.addEventListener('click', function () {
      var quoi = b.getAttribute('data-export');
      appel('GET', '/api/admin/' + quoi + '?format=csv').then(function (r) { return r.ok ? r.blob() : Promise.reject(); }).then(function (blob) {
        var a = cree('a'); a.href = URL.createObjectURL(blob); a.download = 'roi-' + quoi + '-' + new Date().toISOString().slice(0, 10) + '.csv';
        document.body.appendChild(a); a.click(); a.remove();
        setTimeout(function () { URL.revokeObjectURL(a.href); }, 60000);
      });
    });
  });
})();
