/* R.O.I — RUN ON INVESTMENT · la recherche d'entreprise

   Sous un champ « Entreprise » marqué data-entreprise, propose les entreprises
   du répertoire public (SIRENE, RNE) qui répondent à la saisie : dénomination,
   ou SIREN. Le navigateur n'interroge que le site (GET /api/entreprises) ;
   c'est le serveur qui consulte recherche-entreprises.api.gouv.fr.

   Choisir une entreprise remplit le nom et le SIREN (le champ désigné par
   data-siren). Rien n'est imposé : la saisie reste libre, et si la recherche
   n'est pas disponible (hébergement statique, répertoire muet), le champ se
   comporte comme un champ de texte ordinaire.

     <div class="recherche">
       <input name="entreprise" data-entreprise data-siren="pre-siren" …>
     </div>
     <input type="hidden" id="pre-siren" name="siren">
     <p data-entreprise-note="pre-entreprise"></p>   ← ce qui a été retenu */
(function () {
  'use strict';
  var d = document;
  var script = d.currentScript || d.querySelector('script[src*="entreprise.js"]');
  var racine = script ? script.src.replace(/assets\/entreprise\.js.*$/, '') : './';
  var DELAI = 280, MIN = 3, numero = 0;

  function espace(siren) { return String(siren).replace(/(\d{3})(?=\d)/g, '$1 '); }

  function cherche(q) {
    return fetch(racine + 'api/entreprises?q=' + encodeURIComponent(q), { credentials: 'same-origin' }).then(function (r) {
      if (!r.ok || (r.headers.get('content-type') || '').indexOf('application/json') < 0) { throw new Error('indisponible'); }
      return r.json();
    });
  }

  function installe(champ) {
    var siren = champ.getAttribute('data-siren') ? d.getElementById(champ.getAttribute('data-siren')) : null;
    var note = d.querySelector('[data-entreprise-note="' + champ.id + '"]');
    var liste = d.createElement('ul'), id = 'entreprises-' + (++numero);
    var attente = null, demande = 0, trouvees = [], actif = -1, eteinte = false;
    /* Le SIREN posé par un choix dans la liste : si le nom est retouché ensuite, il ne vaut plus. */
    var choisi = null;

    liste.id = id; liste.className = 'suggestions'; liste.hidden = true;
    liste.setAttribute('role', 'listbox');
    liste.setAttribute('aria-label', 'Entreprises du répertoire public');
    champ.parentNode.appendChild(liste);
    champ.setAttribute('role', 'combobox');
    champ.setAttribute('aria-autocomplete', 'list');
    champ.setAttribute('aria-expanded', 'false');
    champ.setAttribute('aria-controls', id);
    champ.setAttribute('autocomplete', 'off');

    function dit(texte) { if (note) { note.textContent = texte || ''; note.hidden = !texte; } }
    function ferme() {
      liste.hidden = true; actif = -1;
      champ.setAttribute('aria-expanded', 'false'); champ.removeAttribute('aria-activedescendant');
    }
    function marque(i) {
      actif = i;
      [].forEach.call(liste.children, function (li, n) { li.setAttribute('aria-selected', n === i ? 'true' : 'false'); });
      if (i >= 0 && liste.children[i]) {
        champ.setAttribute('aria-activedescendant', liste.children[i].id);
        if (liste.children[i].scrollIntoView) { liste.children[i].scrollIntoView({ block: 'nearest' }); }
      } else { champ.removeAttribute('aria-activedescendant'); }
    }
    function retient(e) {
      champ.value = e.nom.slice(0, champ.maxLength > 0 ? champ.maxLength : 80);
      choisi = { siren: e.siren, nom: champ.value };
      if (siren) { siren.value = siren.type === 'hidden' ? e.siren : espace(e.siren); siren.dispatchEvent(new Event('input', { bubbles: true })); }
      dit('Entreprise retenue : ' + e.nom + ' · SIREN ' + espace(e.siren) + (e.ville ? ' · ' + e.ville : '') + (e.active ? '' : ' · cessée au répertoire'));
      ferme();
      champ.dispatchEvent(new Event('change', { bubbles: true }));
    }
    function montre(entreprises) {
      trouvees = entreprises;
      while (liste.firstChild) { liste.removeChild(liste.firstChild); }
      entreprises.forEach(function (e, i) {
        var li = d.createElement('li'), nom = d.createElement('b'), detail = d.createElement('span');
        li.id = id + '-' + i; li.setAttribute('role', 'option'); li.setAttribute('aria-selected', 'false');
        nom.textContent = e.nom;
        detail.textContent = ['SIREN ' + espace(e.siren), [e.codePostal, e.ville].filter(Boolean).join(' '), e.active ? '' : 'cessée'].filter(Boolean).join(' · ');
        li.appendChild(nom); li.appendChild(detail);
        // mousedown : avant que le champ ne perde le focus.
        li.addEventListener('mousedown', function (ev) { ev.preventDefault(); retient(e); });
        liste.appendChild(li);
      });
      liste.hidden = !entreprises.length; actif = -1;
      champ.setAttribute('aria-expanded', entreprises.length ? 'true' : 'false');
    }
    function lance() {
      var q = champ.value.trim(), moi = ++demande;
      if (eteinte || q.length < MIN) { ferme(); return; }
      cherche(q).then(function (rep) {
        if (moi !== demande || d.activeElement !== champ) { return; }
        // Le répertoire ne répond pas : la saisie reste libre, sans rien signaler.
        montre(rep.disponible ? rep.entreprises || [] : []);
      }).catch(function () { eteinte = true; ferme(); });
    }

    champ.addEventListener('input', function () {
      if (choisi && champ.value !== choisi.nom) {
        // Le nom a été retouché : le SIREN choisi n'est plus celui de ce nom.
        if (siren && siren.value.replace(/\s/g, '') === choisi.siren) { siren.value = ''; }
        choisi = null; dit('');
      }
      clearTimeout(attente); attente = setTimeout(lance, DELAI);
    });
    champ.addEventListener('keydown', function (ev) {
      if (liste.hidden) { return; }
      if (ev.key === 'ArrowDown') { ev.preventDefault(); marque((actif + 1) % trouvees.length); }
      else if (ev.key === 'ArrowUp') { ev.preventDefault(); marque(actif <= 0 ? trouvees.length - 1 : actif - 1); }
      else if (ev.key === 'Enter' && actif >= 0) { ev.preventDefault(); retient(trouvees[actif]); }
      else if (ev.key === 'Escape') { ev.preventDefault(); ferme(); }
    });
    champ.addEventListener('blur', function () { clearTimeout(attente); demande++; ferme(); });
  }

  [].forEach.call(d.querySelectorAll('input[data-entreprise]'), installe);
})();
