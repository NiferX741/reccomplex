package ivorius.reccomplex;

import com.mojang.blaze3d.matrix.MatrixStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.gui.widget.button.Button;
import net.minecraft.util.text.StringTextComponent;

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
    private TextFieldWidget nameBox;
    private TextFieldWidget authorBox;
    private TextFieldWidget weightBox;
    private TextFieldWidget tfBox;

    public EditorScreen(String body) {
        super(new StringTextComponent("Recurrent Complex"));
        load(body);
    }

    public static void open(String text) {
        if (text == null || !text.startsWith("form")) return;
        String body = text.substring(text.indexOf('\n') + 1);
        Screen current = Minecraft.getInstance().screen;
        if (current instanceof EditorScreen) {
            ((EditorScreen) current).load(body);
            ((EditorScreen) current).rebuild();
        } else {
            Minecraft.getInstance().setScreen(new EditorScreen(body));
        }
    }

    @Override
    protected void init() {
        rebuild();
    }

    @Override
    public void tick() {
        if (nameBox != null) nameBox.tick();
        if (authorBox != null) authorBox.tick();
        if (weightBox != null) weightBox.tick();
        if (tfBox != null) tfBox.tick();
    }

    @Override
    public void render(MatrixStack stack, int mouseX, int mouseY, float partial) {
        renderBackground(stack);
        int left = this.width / 2 - 150;
        drawString(stack, this.font, page == 0 ? "Éditeur de structure" : page == 1 ? "Métadonnées" : page == 2 ? "Génération" : "Transformateurs", left, 12, 0xFFFFFF);
        drawString(stack, this.font, info, left, 28, 0xA0A0A0);
        drawString(stack, this.font, "Presse-papiers : " + clip, left, 40, 0xA0A0A0);
        if (msg != null && msg.length() > 0) drawString(stack, this.font, msg, left, this.height - 28, 0xFFCC66);
        if (nameBox != null) nameBox.render(stack, mouseX, mouseY, partial);
        if (authorBox != null) authorBox.render(stack, mouseX, mouseY, partial);
        if (weightBox != null) weightBox.render(stack, mouseX, mouseY, partial);
        if (tfBox != null) tfBox.render(stack, mouseX, mouseY, partial);
        super.render(stack, mouseX, mouseY, partial);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void rebuild() {
        this.buttons.clear();
        this.children.clear();
        nameBox = authorBox = weightBox = tfBox = null;
        int left = this.width / 2 - 150;
        int y = 58;
        if (page == 0) {
            nameBox = field(left, y, 300, name, 64);
            y += 28;
            addButton(new Button(left, y, 96, 20, new StringTextComponent(rot ? "Rotation : oui" : "Rotation : non"), b -> { pull(); rot = !rot; show(0); }));
            addButton(new Button(left + 102, y, 96, 20, new StringTextComponent(mir ? "Miroir : oui" : "Miroir : non"), b -> { pull(); mir = !mir; show(0); }));
            addButton(new Button(left + 204, y, 96, 20, new StringTextComponent(gen ? "Naturel : oui" : "Naturel : non"), b -> { pull(); gen = !gen; show(0); }));
            y += 26;
            addButton(new Button(left, y, 96, 20, new StringTextComponent("Métadonnées"), b -> { pull(); show(1); }));
            addButton(new Button(left + 102, y, 96, 20, new StringTextComponent("Génération"), b -> { pull(); show(2); }));
            addButton(new Button(left + 204, y, 96, 20, new StringTextComponent("Transformateurs"), b -> { pull(); show(3); }));
            y += 26;
            addButton(new Button(left, y, 96, 20, new StringTextComponent("Copier"), b -> send("copy")));
            addButton(new Button(left + 102, y, 96, 20, new StringTextComponent("Coller"), b -> send("paste")));
            addButton(new Button(left + 204, y, 96, 20, new StringTextComponent("Exporter"), b -> send("export")));
            y += 26;
            addButton(new Button(left, y, 146, 20, new StringTextComponent("Enregistrer"), b -> send("save")));
            addButton(new Button(left + 154, y, 146, 20, new StringTextComponent("Fermer"), b -> this.minecraft.setScreen(null)));
        } else if (page == 1) {
            authorBox = field(left, y, 300, author, 64);
            addButton(new Button(left, y + 28, 96, 20, new StringTextComponent("Retour"), b -> { pull(); show(0); }));
        } else if (page == 2) {
            addButton(new Button(left, y, 300, 20, new StringTextComponent("Catégorie : " + cat), b -> { pull(); cat = cycle(cat, CATEGORIES); show(2); }));
            weightBox = field(left, y + 26, 80, weight, 16);
            addButton(new Button(left + 88, y + 26, 212, 20, new StringTextComponent("Hauteur : " + ymode), b -> { pull(); ymode = cycle(ymode, MODES); show(2); }));
            addButton(new Button(left, y + 52, 146, 20, new StringTextComponent("Biome : " + biome), b -> { pull(); biome = cycle(biome, BIOMES); show(2); }));
            addButton(new Button(left + 154, y + 52, 146, 20, new StringTextComponent("Dimension : " + dim), b -> { pull(); dim = cycle(dim, DIMENSIONS); show(2); }));
            addButton(new Button(left, y + 78, 96, 20, new StringTextComponent("Retour"), b -> { pull(); show(0); }));
        } else {
            tfBox = field(left, y, 300, tf, 2000);
            addButton(new Button(left, y + 26, 146, 20, new StringTextComponent("Sol naturel"), b -> append("natural|minecraft:grass_block|4|6")));
            addButton(new Button(left + 154, y + 26, 146, 20, new StringTextComponent("Air naturel"), b -> append("naturalAir|minecraft:cave_air|4|10")));
            addButton(new Button(left, y + 50, 146, 20, new StringTextComponent("Ruines"), b -> append("ruins|minecraft:stone_bricks|0|0.9|0.3|0.04|0.3|0.2|DOWN")));
            addButton(new Button(left + 154, y + 50, 146, 20, new StringTextComponent("Espace négatif"), b -> append("negativeSpace|minecraft:barrier")));
            addButton(new Button(left, y + 76, 96, 20, new StringTextComponent("Retour"), b -> { pull(); show(0); }));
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

    private TextFieldWidget field(int x, int y, int width, String value, int limit) {
        TextFieldWidget field = new TextFieldWidget(this.font, x, y, width, 20, new StringTextComponent(""));
        field.setMaxLength(limit);
        field.setValue(value == null ? "" : value);
        this.children.add(field);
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
