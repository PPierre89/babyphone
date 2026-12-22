package main

import "testing"

// Un appareil bloqué par l'administrateur le reste si le téléphone bébé le retire puis le rappaire, et après un
// redémarrage du serveur. Sinon, il suffisait de rappairer pour lever le blocage.
func TestBlockSurvivesRepairing(t *testing.T) {
	dir := t.TempDir()
	s, err := OpenStore(dir)
	if err != nil {
		t.Fatal(err)
	}
	must := func(err error) {
		t.Helper()
		if err != nil {
			t.Fatal(err)
		}
	}
	sync := func(devices map[string]string) {
		t.Helper()
		_, err := s.Sync("famille1", "bebe0001", devices, nil)
		must(err)
	}
	must(s.Enroll("famille1", "bebe0001", "cle-bebe"))
	sync(map[string]string{"parent01": "cle-parent", "parent02": "cle-autre"})
	must(s.SetBlocked("famille1", "parent01", true))

	sync(map[string]string{"parent02": "cle-autre"}) // retiré
	if s, err = OpenStore(dir); err != nil {         // redémarrage entre les deux
		t.Fatal(err)
	}
	sync(map[string]string{"parent01": "cle-parent", "parent02": "cle-autre"}) // rappairé
	if !s.IsBlocked("famille1", "parent01") {
		t.Fatal("le blocage doit survivre au retrait suivi d'un nouvel appairage")
	}
	if s.IsBlocked("famille1", "parent02") {
		t.Fatal("les autres appareils ne sont pas concernés")
	}

	// L'administrateur le voit bloqué, et lui seul peut lever le blocage.
	blocked := 0
	for _, d := range s.Families()[0].Devices {
		if d.Blocked {
			blocked++
		}
	}
	if blocked != 1 {
		t.Fatalf("un appareil bloqué attendu dans l'administration, %d trouvé(s)", blocked)
	}
	must(s.SetBlocked("famille1", "parent01", false))
	sync(map[string]string{"parent02": "cle-autre"})
	sync(map[string]string{"parent01": "cle-parent"})
	if s.IsBlocked("famille1", "parent01") {
		t.Fatal("un appareil débloqué ne doit pas redevenir bloqué")
	}
}
