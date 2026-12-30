package de.drohnenradar;

/** Dieselbe Ansicht fuer den Bildschirm im Auto. Android Auto zeigt sie nur im Stand; auf dem Handy laeuft die App unabhaengig davon weiter. */
public class CarActivity extends MainActivity {
    @Override protected void onCreate(android.os.Bundle state) {
        super.onCreate(state);
        getSharedPreferences("app", MODE_PRIVATE).edit().putLong("imAuto", System.currentTimeMillis()).apply(); // fuer die Diagnose
    }
}
