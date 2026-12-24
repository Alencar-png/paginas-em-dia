package br.com.paginasemdia;

import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

final class SettingsSheet {
    private SettingsSheet() {}

    static void show(MainActivity activity) {
        Look ui = activity.ui;
        Look.Palette p = ui.p;
        LinearLayout body = ui.col();
        body.addView(ui.label("Tema", 15, p.ink()));
        LinearLayout themes = ui.row();
        for (int i = 0; i < Look.PALETTES.length; i++) {
            int theme = i;
            Look.Palette example = Look.PALETTES[i];
            boolean selected = activity.store.theme() == i;
            LinearLayout choice = ui.col();
            choice.setGravity(Gravity.CENTER);
            ui.padding(choice, 3, 8);
            choice.setBackground(ui.ripple(ui.bordered(example.paper(),
                    selected ? p.accent() : p.line(), 12), 12));
            TextView preview = ui.text("Aa", 19, example.ink());
            preview.setTypeface(Look.SERIF_BOLD);
            choice.addView(preview);
            TextView title = ui.label(example.title(), 12, example.ink());
            ui.fit(title, 10, 12);
            title.setGravity(Gravity.CENTER);
            choice.addView(title, ui.gap(-1, 23, 1));
            choice.setSelected(selected);
            ui.interactive(choice, "Tema " + example.title() + (selected ? ", selecionado" : ""), () -> {
                if (selected) return;
                activity.store.setTheme(theme);
                activity.closeSheet();
                activity.changeAppearance();
                show(activity);
            });
            LinearLayout.LayoutParams widths = new LinearLayout.LayoutParams(0, -1, 1);
            if (i > 0) widths.leftMargin = ui.d(7);
            themes.addView(choice, widths);
        }
        body.addView(themes, ui.gap(-1, -2, 8));

        body.addView(ui.space(17));
        body.addView(ui.separator());
        body.addView(ui.label("Tamanho do texto", 15, p.ink()), ui.gap(-1, -2, 12));
        LinearLayout size = ui.row();
        size.addView(ui.action("A−", null, false, () -> adjust(activity, -2)));
        TextView current = ui.label(String.valueOf(activity.store.fontSize()), 16, p.ink());
        current.setGravity(Gravity.CENTER);
        size.addView(current, new LinearLayout.LayoutParams(0, -2, 1));
        size.addView(ui.action("A+", null, false, () -> adjust(activity, 2)));
        body.addView(size, ui.gap(-1, -2, 7));
        body.addView(ui.space(10));
        body.addView(ui.separator());
        Switch bionic = new Switch(activity);
        bionic.setText("Leitura biónica");
        bionic.setTextSize(15);
        bionic.setTypeface(Look.MEDIUM);
        bionic.setTextColor(p.ink());
        int[][] states = {{android.R.attr.state_checked}, {}};
        bionic.setThumbTintList(new ColorStateList(states, new int[]{p.accent(), p.subtle()}));
        bionic.setTrackTintList(new ColorStateList(states, new int[]{p.tint(), p.track()}));
        bionic.setChecked(activity.store.bionic());
        bionic.setMinimumHeight(ui.d(48));
        bionic.setSwitchPadding(ui.d(10));
        bionic.setOnCheckedChangeListener((button, checked) -> {
            activity.store.setBionic(checked);
            activity.changeAppearance();
        });
        body.addView(bionic, ui.gap(-1, -2, 4));
        LinearLayout description = ui.col();
        TextView explanation = ui.text("Realça o começo das palavras.", 13, p.subtle());
        description.addView(explanation);
        TextView example = ui.text("", 15, p.ink());
        example.setText(android.text.Html.fromHtml("<b>Co</b>mece a <b>le</b>itura no <b>seu</b> <b>rit</b>mo.",
                android.text.Html.FROM_HTML_MODE_COMPACT));
        description.addView(example, ui.gap(-1, -2, 9));
        description.setPadding(0, 0, 0, ui.d(6));
        body.addView(description);
        body.addView(ui.separator());
        choices(activity, body, "Fonte", new String[]{"Serifada", "Sem serifa"}, activity.store.sans() ? 1 : 0,
                value -> activity.store.setSans(value == 1));
        choices(activity, body, "Espaço entre linhas", new String[]{"1,4", "1,65", "1,95"}, activity.store.spacing(),
                activity.store::setSpacing);
        choices(activity, body, "Virar a página", new String[]{"Folhear", "Deslizar", "Sem animação"},
                activity.store.turnStyle(), activity.store::setTurnStyle);
        activity.showSheet("Ajustes de leitura", body);
    }

    private static void choices(MainActivity activity, LinearLayout body, String name, String[] labels,
                                int selected, java.util.function.IntConsumer change) {
        Look ui = activity.ui;
        body.addView(ui.label(name, 15, ui.p.ink()), ui.gap(-1, -2, 12));
        LinearLayout row = ui.row();
        for (int i = 0; i < labels.length; i++) {
            int option = i;
            TextView button = ui.label(labels[i], 13, selected == i ? ui.p.onAccent() : ui.p.accent());
            ui.fit(button, 11, 14);
            button.setGravity(Gravity.CENTER);
            button.setSelected(i == selected);
            button.setBackground(ui.ripple(ui.rounded(i == selected ? ui.p.accent() : ui.p.tint(), 12), 12));
            ui.interactive(button, name + ", " + labels[i], () -> {
                if (option == selected) return;
                change.accept(option);
                activity.changeAppearance();
                show(activity);
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, ui.d(48), 1);
            if (i > 0) params.leftMargin = ui.d(6);
            row.addView(button, params);
        }
        body.addView(row, ui.gap(-1, -2, 7));
    }

    private static void adjust(MainActivity activity, int delta) {
        int previous = activity.store.fontSize();
        int updated = Math.max(14, Math.min(34, previous + delta));
        if (previous == updated) return;
        activity.store.setFontSize(updated);
        activity.closeSheet();
        activity.changeAppearance();
        show(activity);
    }
}
