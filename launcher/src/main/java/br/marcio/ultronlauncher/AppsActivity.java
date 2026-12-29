package br.marcio.ultronlauncher;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.ListView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Lista simples de apps abríveis instalados. */
public class AppsActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        MainActivity.imersivo(this);
        PackageManager pm = getPackageManager();
        List<String> nomes = new ArrayList<>();
        List<Intent> intents = new ArrayList<>();
        List<ApplicationInfo> apps = pm.getInstalledApplications(0);
        Collections.sort(apps, (a, c) -> pm.getApplicationLabel(a).toString()
                .compareToIgnoreCase(pm.getApplicationLabel(c).toString()));
        for (ApplicationInfo app : apps) {
            Intent i = pm.getLaunchIntentForPackage(app.packageName);
            if (i != null && !app.packageName.equals(getPackageName())) {
                nomes.add(pm.getApplicationLabel(app).toString());
                intents.add(i);
            }
        }
        ListView lista = new ListView(this);
        lista.setBackgroundColor(Color.BLACK);
        ArrayAdapter<String> adaptador = new ArrayAdapter<String>(
                this, android.R.layout.simple_list_item_1, nomes) {
            @Override public android.view.View getView(int pos, android.view.View v,
                                                       android.view.ViewGroup pai) {
                android.widget.TextView t = (android.widget.TextView)
                        super.getView(pos, v, pai);
                t.setTextColor(Color.WHITE);
                t.setTextSize(24);
                t.setPadding(36, 22, 36, 22);
                return t;
            }
        };
        lista.setAdapter(adaptador);
        lista.setOnItemClickListener((pai, v, pos, id) -> startActivity(intents.get(pos)));
        setContentView(lista);
    }
}
