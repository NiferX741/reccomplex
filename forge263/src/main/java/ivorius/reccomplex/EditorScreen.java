package ivorius.reccomplex;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** In-game structure editor. Client only; the server opens it with a packet. */
public class EditorScreen extends Screen {
    private static final String[] CATEGORIES = {"decoration", "frequent", "adventure", "rare", "ultrarare"};
    private static final String[] MODES = {"surface", "bedrock", "sealevel", "top", "underwater"};
    private static final String[] BIOMES = {"overworld", "underground", "ocean"};
    private static final String[] DIMENSIONS = {"overworld", "nether", "end", "anyplanet"};

    private int page;
    private String msg = "";
    private String name = "nouvelle_structure";
    private String author = "";
    private String cat = "decoration";
    private String weight = "1";
    private String ymode = "surface";
    private String biome = "overworld";
    private String dim = "overworld";
    private String tf = "";
    private String info = "";
    private String clip = "";
    private boolean rot = true;
    private boolean mir;
    private boolean gen;
    private EditBox nameBox;
    private EditBox authorBox;
    private EditBox weightBox;
    private EditBox tfBox;

    public EditorScreen(String body) {
        super(Component.literal("Recurrent Complex"));
        load(body);
    }

    private static EditorScreen openScreen;

    public static void open(String text) {
        if (text == null || !text.startsWith("form")) return;
        String body = text.substring(text.indexOf('\n') + 1);
        if (openScreen != null) {
            openScreen.load(body);
            openScreen.rebuild();
        } else {
            Minecraft.getInstance().setScreenAndShow(new EditorScreen(body));
        }
    }

    @Override
    public void added() {
        super.added();
        openScreen = this;
    }

    @Override
    public void removed() {
        if (openScreen == this) openScreen = null;
        super.removed();
    }

    @Override
    protected void init() {
        rebuild();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partial) {
        extractMenuBackground(graphics);
        int left = this.width / 2 - 150;
        graphics.text(this.font, page == 0 ? "Éditeur de structure" : page == 1 ? "Métadonnées" : page == 2 ? "Génération" : "Transformateurs", left, 12, 0xFFFFFF);
        graphics.text(this.font, info, left, 28, 0xA0A0A0);
        graphics.text(this.font, "Presse-papiers : " + clip, left, 40, 0xA0A0A0);
        if (msg != null && msg.length() > 0) graphics.text(this.font, msg, left, this.height - 28, 0xFFCC66);
        super.extractRenderState(graphics, mouseX, mouseY, partial);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void rebuild() {
        clearWidgets();
        nameBox = authorBox = weightBox = tfBox = null;
        int left = this.width / 2 - 150;
        int y = 58;
        if (page == 0) {
            nameBox = field(left, y, 300, name, 64);
            y += 28;
            addRenderableWidget(Button.builder(Component.literal(rot ? "Rotation : oui" : "Rotation : non"), b -> { pull(); rot = !rot; show(0); }).bounds(left, y, 96, 20).build());
            addRenderableWidget(Button.builder(Component.literal(mir ? "Miroir : oui" : "Miroir : non"), b -> { pull(); mir = !mir; show(0); }).bounds(left + 102, y, 96, 20).build());
            addRenderableWidget(Button.builder(Component.literal(gen ? "Naturel : oui" : "Naturel : non"), b -> { pull(); gen = !gen; show(0); }).bounds(left + 204, y, 96, 20).build());
            y += 26;
            addRenderableWidget(Button.builder(Component.literal("Métadonnées"), b -> { pull(); show(1); }).bounds(left, y, 96, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Génération"), b -> { pull(); show(2); }).bounds(left + 102, y, 96, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Transformateurs"), b -> { pull(); show(3); }).bounds(left + 204, y, 96, 20).build());
            y += 26;
            addRenderableWidget(Button.builder(Component.literal("Copier"), b -> send("copy")).bounds(left, y, 96, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Coller"), b -> send("paste")).bounds(left + 102, y, 96, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Exporter"), b -> send("export")).bounds(left + 204, y, 96, 20).build());
            y += 26;
            addRenderableWidget(Button.builder(Component.literal("Enregistrer"), b -> send("save")).bounds(left, y, 146, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Fermer"), b -> this.minecraft.setScreenAndShow(null)).bounds(left + 154, y, 146, 20).build());
        } else if (page == 1) {
            authorBox = field(left, y, 300, author, 64);
            addRenderableWidget(Button.builder(Component.literal("Retour"), b -> { pull(); show(0); }).bounds(left, y + 28, 96, 20).build());
        } else if (page == 2) {
            addRenderableWidget(Button.builder(Component.literal("Catégorie : " + cat), b -> { pull(); cat = cycle(cat, CATEGORIES); show(2); }).bounds(left, y, 300, 20).build());
            weightBox = field(left, y + 26, 80, weight, 16);
            addRenderableWidget(Button.builder(Component.literal("Hauteur : " + ymode), b -> { pull(); ymode = cycle(ymode, MODES); show(2); }).bounds(left + 88, y + 26, 212, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Biome : " + biome), b -> { pull(); biome = cycle(biome, BIOMES); show(2); }).bounds(left, y + 52, 146, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Dimension : " + dim), b -> { pull(); dim = cycle(dim, DIMENSIONS); show(2); }).bounds(left + 154, y + 52, 146, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Retour"), b -> { pull(); show(0); }).bounds(left, y + 78, 96, 20).build());
        } else {
            tfBox = field(left, y, 300, tf, 2000);
            addRenderableWidget(Button.builder(Component.literal("Sol naturel"), b -> append("natural|minecraft:grass_block|4|6")).bounds(left, y + 26, 146, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Air naturel"), b -> append("naturalAir|minecraft:cave_air|4|10")).bounds(left + 154, y + 26, 146, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Ruines"), b -> append("ruins|minecraft:stone_bricks|0|0.9|0.3|0.04|0.3|0.2|DOWN")).bounds(left, y + 50, 146, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Espace négatif"), b -> append("negativeSpace|minecraft:barrier")).bounds(left + 154, y + 50, 146, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Retour"), b -> { pull(); show(0); }).bounds(left, y + 76, 96, 20).build());
        }
    }

    private void show(int next) {
        page = next;
        rebuild();
    }

    private void append(String piece) {
        pull();
        if (tf.length() > 0 && !tf.endsWith(";")) tf = tf + ";";
        tf = tf + piece;
        show(3);
    }

    private EditBox field(int x, int y, int width, String value, int limit) {
        EditBox field = new EditBox(this.font, x, y, width, 20, Component.literal(""));
        field.setMaxLength(limit);
        field.setValue(value == null ? "" : value);
        addRenderableWidget(field);
        return field;
    }

    private void pull() {
        if (nameBox != null) name = nameBox.getValue().trim();
        if (authorBox != null) author = authorBox.getValue();
        if (weightBox != null) weight = weightBox.getValue().trim();
        if (tfBox != null) tf = tfBox.getValue().trim();
    }

    private void send(String action) {
        pull();
        StringBuilder body = new StringBuilder(action);
        body.append("\nname=").append(name);
        body.append("\nauthor=").append(author);
        body.append("\nrot=").append(rot ? "1" : "0");
        body.append("\nmir=").append(mir ? "1" : "0");
        body.append("\ngen=").append(gen ? "1" : "0");
        body.append("\ncat=").append(cat);
        body.append("\nweight=").append(weight);
        body.append("\nymode=").append(ymode);
        body.append("\nbiome=").append(biome);
        body.append("\ndim=").append(dim);
        body.append("\ntf=").append(tf);
        RecurrentComplex.sendEdit(body.toString());
    }

    private void load(String body) {
        String[] lines = body.split("\n");
        for (int i = 0; i < lines.length; i++) {
            int eq = lines[i].indexOf('=');
            if (eq <= 0) continue;
            String key = lines[i].substring(0, eq);
            String value = lines[i].substring(eq + 1);
            if ("msg".equals(key)) msg = value;
            else if ("name".equals(key)) name = value;
            else if ("author".equals(key)) author = value;
            else if ("rot".equals(key)) rot = "1".equals(value);
            else if ("mir".equals(key)) mir = "1".equals(value);
            else if ("gen".equals(key)) gen = "1".equals(value);
            else if ("cat".equals(key)) cat = value;
            else if ("weight".equals(key)) weight = value;
            else if ("ymode".equals(key)) ymode = value;
            else if ("biome".equals(key)) biome = value;
            else if ("dim".equals(key)) dim = value;
            else if ("tf".equals(key)) tf = value;
            else if ("info".equals(key)) info = value;
            else if ("clip".equals(key)) clip = value;
        }
    }

    private static String cycle(String current, String[] values) {
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(current)) return values[(i + 1) % values.length];
        }
        return values[0];
    }
}
