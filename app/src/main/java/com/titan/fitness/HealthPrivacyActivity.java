package com.titan.fitness;
public final class HealthPrivacyActivity extends android.app.Activity {
    @Override public void onCreate(android.os.Bundle state){super.onCreate(state);new android.app.AlertDialog.Builder(this).setTitle("TITAN – Datenschutz").setMessage("TITAN liest nach deiner Zustimmung ausschließlich aggregierte Schrittzahlen für das ausgewählte Datum. Sie werden lokal gespeichert, nicht an einen Server übertragen und nur auf deine Anfrage exportiert. Du kannst die Berechtigung in Health Connect widerrufen und die Daten in TITAN zurücksetzen. Exportdateien enthalten persönliche Gesundheitsdaten.").setPositiveButton("Schließen",(d,w)->finish()).setOnCancelListener(d->finish()).show();}
}
