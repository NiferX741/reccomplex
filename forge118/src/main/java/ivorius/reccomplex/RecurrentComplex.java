package ivorius.reccomplex;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.CommandNode;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.TextComponent;
import net.minecraft.network.chat.TranslatableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.StructureFeatureManager;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.ConfiguredStructureFeature;
import net.minecraft.world.level.levelgen.feature.StructureFeature;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.material.Material;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

@Mod("reccomplex")
public class RecurrentComplex {
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(new ResourceLocation("reccomplex", "edit"), () -> "1", "1"::equals, "1"::equals);
    private static final DynamicCommandExceptionType LOCATE_FAILED = new DynamicCommandExceptionType(name -> new TranslatableComponent("commands.locate.failed", name));
    private static final ArrayDeque<Pending> QUEUE = new ArrayDeque<Pending>();
    private static final Set<String> PENDING = new HashSet<String>();

    public RecurrentComplex() {
        MinecraftForge.EVENT_BUS.addListener(this::onServerStart);
        MinecraftForge.EVENT_BUS.register(this);
        CHANNEL.registerMessage(0, EditMsg.class, EditMsg::encode, EditMsg::decode, EditMsg::handle);
    }

    private void onServerStart(ServerStartingEvent event) {
        RcEngine.INSTANCE.load(RecurrentComplex.class, FMLPaths.CONFIGDIR.get().toFile());
    }

    @SubscribeEvent
    public void onChunk(ChunkEvent.Load event) {
        if (!(event.getWorld() instanceof ServerLevel)) return;
        ServerLevel level = (ServerLevel) event.getWorld();
        if (level.isClientSide()) return;
        if (!(event.getChunk() instanceof LevelChunk)) return;
        LevelChunk chunk = (LevelChunk) event.getChunk();
        if (chunk.getInhabitedTime() > 0) return;
        String key = level.dimension().location() + ":" + chunk.getPos().x + ":" + chunk.getPos().z;
        if (!PENDING.add(key)) return;
        QUEUE.add(new Pending(level.dimension().location().toString(), chunk.getPos().x, chunk.getPos().z, key));
    }

    @SubscribeEvent
    public void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || QUEUE.isEmpty()) return;
        int budget = 2;
        while (budget-- > 0 && !QUEUE.isEmpty()) {
            Pending pending = QUEUE.poll();
            ServerLevel level = null;
            for (ServerLevel candidate : server.getAllLevels()) {
                if (candidate.dimension().location().toString().equals(pending.dimension)) {
                    level = candidate;
                    break;
                }
            }
            if (level == null) {
                PENDING.remove(pending.key);
                continue;
            }
            LevelChunk chunk = level.getChunkSource().getChunkNow(pending.x, pending.z);
            if (chunk == null) {
                PENDING.remove(pending.key);
                continue;
            }
            Random random = new Random(level.getSeed() ^ (pending.x * 341873128712L) ^ (pending.z * 132897987541L));
            View view = new View(level);
            RcEngine.INSTANCE.generateChunk(view, pending.x, pending.z, random);
            int[] village = villageBox(level, pending.x, pending.z);
            if (village != null) RcEngine.INSTANCE.decorateVillage(view, village[0], village[1], village[2], village[3], random);
            PENDING.remove(pending.key);
        }
    }

    @SubscribeEvent
    public void onCommands(RegisterCommandsEvent event) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("rc").requires(source -> source.hasPermission(2));
        root.then(Commands.literal("list").executes(ctx -> list(ctx.getSource())));
        root.then(Commands.literal("reload").executes(ctx -> {
            RcEngine.INSTANCE.load(RecurrentComplex.class, FMLPaths.CONFIGDIR.get().toFile());
            registerLocate(ctx.getSource().getServer().getCommands().getDispatcher());
            ctx.getSource().sendSuccess(new TextComponent("Recurrent Complex reloaded: " + RcEngine.INSTANCE.structureCount() + " structures"), true);
            return 1;
        }));
        root.then(Commands.literal("front").executes(ctx -> front(ctx.getSource(), null))
                .then(Commands.argument("id", StringArgumentType.word()).suggests(RecurrentComplex::suggest)
                        .executes(ctx -> front(ctx.getSource(), StringArgumentType.getString(ctx, "id")))));
        root.then(Commands.literal("spawn")
                .then(Commands.argument("id", StringArgumentType.word()).suggests(RecurrentComplex::suggest)
                        .executes(ctx -> front(ctx.getSource(), StringArgumentType.getString(ctx, "id")))
                        .then(Commands.argument("x", IntegerArgumentType.integer())
                                .then(Commands.argument("y", IntegerArgumentType.integer())
                                        .then(Commands.argument("z", IntegerArgumentType.integer())
                                                .executes(ctx -> spawn(ctx.getSource(), StringArgumentType.getString(ctx, "id"),
                                                        IntegerArgumentType.getInteger(ctx, "x"),
                                                        IntegerArgumentType.getInteger(ctx, "y"),
                                                        IntegerArgumentType.getInteger(ctx, "z"))))))));
        editor(root);
        event.getDispatcher().register(root);
        RcEngine.INSTANCE.load(RecurrentComplex.class, FMLPaths.CONFIGDIR.get().toFile());
        registerLocate(event.getDispatcher());
    }

    private static void registerLocate(CommandDispatcher<CommandSourceStack> dispatcher) {
        CommandNode<CommandSourceStack> locate = dispatcher.getRoot().getChild("locate");
        LiteralArgumentBuilder<CommandSourceStack> branch = Commands.literal("locate");
        boolean added = false;
        for (String id : RcEngine.INSTANCE.ids()) {
            if (id.indexOf(' ') >= 0) continue;
            added |= addLocate(branch, locate, id, id);
            added |= addLocate(branch, locate, "reccomplex:" + id, id);
        }
        if (added) dispatcher.register(branch);
    }

    private static boolean addLocate(LiteralArgumentBuilder<CommandSourceStack> branch, CommandNode<CommandSourceStack> parent, String literal, String id) {
        if (parent != null && parent.getChild(literal) != null) return false;
        final String structureId = id;
        branch.then(Commands.literal(literal).executes(ctx -> locateAt(ctx.getSource(), structureId)));
        return true;
    }

    private static int locateAt(CommandSourceStack source, String id) throws CommandSyntaxException {
        BlockPos origin = new BlockPos(source.getPosition());
        int[] found = RcEngine.INSTANCE.locate(new View(source.getLevel()), id, origin.getX(), origin.getZ());
        if (found == null) throw LOCATE_FAILED.create("reccomplex:" + id);
        int distance = (int) Math.sqrt((found[0] - origin.getX()) * (double) (found[0] - origin.getX()) + (found[2] - origin.getZ()) * (double) (found[2] - origin.getZ()));
        MutableComponent coords = ComponentUtils.wrapInSquareBrackets(new TranslatableComponent("chat.coordinates", Integer.valueOf(found[0]), Integer.valueOf(found[1]), Integer.valueOf(found[2]))).withStyle(style -> style.withColor(ChatFormatting.GREEN).withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, "/tp @s " + found[0] + " " + found[1] + " " + found[2])).withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new TranslatableComponent("chat.coordinates.tooltip"))));
        source.sendSuccess(new TranslatableComponent("commands.locate.success", "reccomplex:" + id, coords, Integer.valueOf(distance)), false);
        return distance;
    }

    private static void editor(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(Commands.literal("select")
                .then(Commands.literal("clear").executes(ctx -> act(ctx.getSource(), "clear")))
                .then(Commands.literal("get").executes(ctx -> act(ctx.getSource(), "get")))
                .then(point("point1")).then(point("point2")).then(point("both")));
        root.then(Commands.literal("copy").executes(ctx -> {
            ServerPlayer player = player(ctx.getSource());
            if (player == null) return 0;
            return reply(ctx.getSource(), RcEdit.copy(new View(player.getLevel()), player.getUUID().toString()));
        }));
        root.then(Commands.literal("paste").executes(ctx -> paste(ctx.getSource(), null, null, null, 0, false))
                .then(Commands.argument("x", StringArgumentType.word())
                        .then(Commands.argument("y", StringArgumentType.word())
                                .then(Commands.argument("z", StringArgumentType.word())
                                        .executes(ctx -> paste(ctx.getSource(), StringArgumentType.getString(ctx, "x"), StringArgumentType.getString(ctx, "y"), StringArgumentType.getString(ctx, "z"), 0, false))
                                        .then(Commands.argument("turns", IntegerArgumentType.integer(0, 3))
                                                .executes(ctx -> paste(ctx.getSource(), StringArgumentType.getString(ctx, "x"), StringArgumentType.getString(ctx, "y"), StringArgumentType.getString(ctx, "z"), IntegerArgumentType.getInteger(ctx, "turns"), false))
                                                .then(Commands.argument("mirror", BoolArgumentType.bool())
                                                        .executes(ctx -> paste(ctx.getSource(), StringArgumentType.getString(ctx, "x"), StringArgumentType.getString(ctx, "y"), StringArgumentType.getString(ctx, "z"), IntegerArgumentType.getInteger(ctx, "turns"), BoolArgumentType.getBool(ctx, "mirror")))))))));
        root.then(Commands.literal("exportschematic").executes(ctx -> export(ctx.getSource(), "selection"))
                .then(Commands.argument("name", StringArgumentType.word()).executes(ctx -> export(ctx.getSource(), StringArgumentType.getString(ctx, "name")))));
        root.then(Commands.literal("importschematic")
                .then(Commands.argument("x", StringArgumentType.word())
                        .then(Commands.argument("y", StringArgumentType.word())
                                .then(Commands.argument("z", StringArgumentType.word())
                                        .then(Commands.argument("name", StringArgumentType.greedyString()).suggests(RecurrentComplex::schematics)
                                                .executes(ctx -> importAt(ctx.getSource(), StringArgumentType.getString(ctx, "x"), StringArgumentType.getString(ctx, "y"), StringArgumentType.getString(ctx, "z"), StringArgumentType.getString(ctx, "name"))))))));
        root.then(Commands.literal("edit").executes(ctx -> edit(ctx.getSource(), null))
                .then(Commands.argument("id", StringArgumentType.word()).suggests(RecurrentComplex::suggest)
                        .executes(ctx -> edit(ctx.getSource(), StringArgumentType.getString(ctx, "id")))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> point(String mode) {
        return Commands.literal(mode).executes(ctx -> {
            ServerPlayer player = player(ctx.getSource());
            if (player == null) return 0;
            BlockPos pos = player.blockPosition();
            return reply(ctx.getSource(), RcEdit.select(player.getUUID().toString(), mode, pos.getX(), pos.getY(), pos.getZ()));
        }).then(Commands.argument("x", StringArgumentType.word()).then(Commands.argument("y", StringArgumentType.word()).then(Commands.argument("z", StringArgumentType.word()).executes(ctx -> {
            ServerPlayer player = player(ctx.getSource());
            if (player == null) return 0;
            BlockPos pos = player.blockPosition();
            try {
                int x = RcEdit.coord(StringArgumentType.getString(ctx, "x"), pos.getX());
                int y = RcEdit.coord(StringArgumentType.getString(ctx, "y"), pos.getY());
                int z = RcEdit.coord(StringArgumentType.getString(ctx, "z"), pos.getZ());
                return reply(ctx.getSource(), RcEdit.select(player.getUUID().toString(), mode, x, y, z));
            } catch (NumberFormatException ex) {
                return reply(ctx.getSource(), "Coordonnée illisible.");
            }
        }))));
    }

    private static int act(CommandSourceStack source, String mode) {
        ServerPlayer player = player(source);
        if (player == null) return 0;
        return reply(source, RcEdit.select(player.getUUID().toString(), mode, 0, 0, 0));
    }

    private static int paste(CommandSourceStack source, String xs, String ys, String zs, int turns, boolean mirror) {
        ServerPlayer player = player(source);
        if (player == null) return 0;
        BlockPos pos = player.blockPosition();
        try {
            int x = xs == null ? pos.getX() : RcEdit.coord(xs, pos.getX());
            int y = ys == null ? pos.getY() : RcEdit.coord(ys, pos.getY());
            int z = zs == null ? pos.getZ() : RcEdit.coord(zs, pos.getZ());
            return reply(source, RcEdit.paste(new View(player.getLevel()), player.getUUID().toString(), x, y, z, turns, mirror));
        } catch (NumberFormatException ex) {
            return reply(source, "Coordonnée illisible.");
        }
    }

    private static int export(CommandSourceStack source, String name) {
        ServerPlayer player = player(source);
        if (player == null) return 0;
        return reply(source, RcEdit.exportSchematic(FMLPaths.CONFIGDIR.get().toFile(), new View(player.getLevel()), player.getUUID().toString(), name));
    }

    private static int importAt(CommandSourceStack source, String xs, String ys, String zs, String name) {
        ServerPlayer player = player(source);
        if (player == null) return 0;
        BlockPos pos = player.blockPosition();
        try {
            int x = RcEdit.coord(xs, pos.getX());
            int y = RcEdit.coord(ys, pos.getY());
            int z = RcEdit.coord(zs, pos.getZ());
            return reply(source, RcEdit.importSchematic(FMLPaths.CONFIGDIR.get().toFile(), new View(player.getLevel()), name, x, y, z));
        } catch (NumberFormatException ex) {
            return reply(source, "Coordonnée illisible.");
        }
    }

    private static int edit(CommandSourceStack source, String id) {
        ServerPlayer player = player(source);
        if (player == null) return 0;
        if (id != null) RcEdit.name(player.getUUID().toString(), id);
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new EditMsg(RcEdit.form(player.getUUID().toString())));
        return reply(source, "Éditeur ouvert.");
    }

    private static ServerPlayer player(CommandSourceStack source) {
        if (source.getEntity() instanceof ServerPlayer) return (ServerPlayer) source.getEntity();
        source.sendSuccess(new TextComponent("Commande réservée à un joueur."), false);
        return null;
    }

    private static int reply(CommandSourceStack source, String text) {
        source.sendSuccess(new TextComponent(text), false);
        return 1;
    }

    private static CompletableFuture<Suggestions> schematics(CommandContext<CommandSourceStack> ctx, SuggestionsBuilder builder) {
        String rest = builder.getRemaining().toLowerCase();
        for (String name : RcEdit.schematicNames(FMLPaths.CONFIGDIR.get().toFile())) {
            if (name.toLowerCase().startsWith(rest)) builder.suggest(name);
        }
        return builder.buildFuture();
    }

    public static void sendEdit(String text) {
        CHANNEL.send(PacketDistributor.SERVER.noArg(), new EditMsg(text));
    }

    private static void onEdit(ServerPlayer player, String text) {
        BlockPos pos = player.blockPosition();
        String reply = RcEdit.apply(new View(player.getLevel()), FMLPaths.CONFIGDIR.get().toFile(), player.getUUID().toString(), text, pos.getX(), pos.getY(), pos.getZ());
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new EditMsg(reply));
    }

    public static final class EditMsg {
        final String text;
        public EditMsg(String text) { this.text = text == null ? "" : text; }
        public static void encode(EditMsg msg, FriendlyByteBuf buf) { buf.writeUtf(msg.text); }
        public static EditMsg decode(FriendlyByteBuf buf) { return new EditMsg(buf.readUtf()); }
        public static void handle(EditMsg msg, java.util.function.Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> {
                if (ctx.get().getSender() == null) {
                    try {
                        Class.forName("ivorius.reccomplex.EditorScreen").getMethod("open", String.class).invoke(null, msg.text);
                    } catch (Throwable ignored) { }
                } else {
                    onEdit(ctx.get().getSender(), msg.text);
                }
            });
            ctx.get().setPacketHandled(true);
        }
    }

    private static int[] villageBox(ServerLevel level, int chunkX, int chunkZ) {
        Registry<ConfiguredStructureFeature<?, ?>> registry = level.registryAccess().registryOrThrow(Registry.CONFIGURED_STRUCTURE_FEATURE_REGISTRY);
        StructureFeatureManager manager = level.structureFeatureManager();
        SectionPos section = SectionPos.of(chunkX, 0, chunkZ);
        for (ConfiguredStructureFeature<?, ?> feature : registry) {
            if (feature.feature != StructureFeature.VILLAGE) continue;
            List<StructureStart> starts = manager.startsForFeature(section, feature);
            for (int i = 0; i < starts.size(); i++) {
                StructureStart start = starts.get(i);
                if (start == null || !start.isValid()) continue;
                if (start.getChunkPos().x != chunkX || start.getChunkPos().z != chunkZ) continue;
                BoundingBox box = start.getBoundingBox();
                return new int[]{box.minX(), box.minZ(), box.maxX(), box.maxZ()};
            }
        }
        return null;
    }

    private static int list(CommandSourceStack source) {
        List<String> ids = RcEngine.INSTANCE.ids();
        source.sendSuccess(new TextComponent("Structures: " + ids.size()), false);
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) {
            if (line.length() > 0) line.append(", ");
            line.append(ids.get(i));
            if (line.length() > 180) {
                source.sendSuccess(new TextComponent(line.toString()), false);
                line.setLength(0);
            }
        }
        if (line.length() > 0) source.sendSuccess(new TextComponent(line.toString()), false);
        return ids.size();
    }

    private static int[] look(CommandSourceStack source) {
        int stepX = 0;
        int stepZ = 1;
        net.minecraft.world.entity.Entity entity = source.getEntity();
        if (entity != null) {
            net.minecraft.core.Direction facing = entity.getDirection();
            stepX = facing.getStepX();
            stepZ = facing.getStepZ();
        }
        net.minecraft.world.phys.Vec3 pos = source.getPosition();
        return new int[]{(int) Math.floor(pos.x), (int) Math.floor(pos.y), (int) Math.floor(pos.z), stepX, stepZ};
    }

    private static int front(CommandSourceStack source, String id) {
        if (id != null && !RcEngine.INSTANCE.known(id)) {
            source.sendSuccess(new TextComponent("Structure inconnue " + id), false);
            return 0;
        }
        int[] at = look(source);
        ServerLevel level = source.getLevel();
        View view = new View(level);
        java.util.Random random = new java.util.Random(level.getSeed() ^ at[0] ^ at[2]);
        if (id != null) {
            boolean placed = RcEngine.INSTANCE.spawnAhead(view, id, at[0], at[1], at[2], at[3], at[4], random);
            source.sendSuccess(new TextComponent(placed ? id + " posée devant toi." : "Impossible de poser " + id), true);
            return placed ? 1 : 0;
        }
        int count = RcEngine.INSTANCE.spawnRow(view, at[0], at[1], at[2], at[3], at[4], random);
        source.sendSuccess(new TextComponent(count + " structures posées devant toi."), true);
        return count;
    }

    private static int spawn(CommandSourceStack source, String id, int x, int y, int z) {
        if (!RcEngine.INSTANCE.known(id)) {
            source.sendSuccess(new TextComponent("Unknown structure " + id), false);
            return 0;
        }
        ServerLevel level = source.getLevel();
        net.minecraft.world.phys.Vec3 pos = source.getPosition();
        boolean here = x == Integer.MIN_VALUE;
        int px = here ? (int) Math.floor(pos.x) : x;
        int py = here ? (int) Math.floor(pos.y) : y;
        int pz = here ? (int) Math.floor(pos.z) : z;
        boolean placed = RcEngine.INSTANCE.spawn(new View(level), id, px, py, pz, new Random(level.getSeed() ^ px ^ pz), here);
        source.sendSuccess(new TextComponent(placed ? "Spawned " + id : "Could not spawn " + id), true);
        return placed ? 1 : 0;
    }

    private static CompletableFuture<Suggestions> suggest(CommandContext<CommandSourceStack> ctx, SuggestionsBuilder builder) {
        String rest = builder.getRemaining().toLowerCase();
        for (String id : RcEngine.INSTANCE.ids()) {
            if (id.toLowerCase().startsWith(rest)) builder.suggest(id);
        }
        return builder.buildFuture();
    }

    private static final class Pending {
        final String dimension;
        final int x;
        final int z;
        final String key;
        Pending(String dimension, int x, int z, String key) {
            this.dimension = dimension;
            this.x = x;
            this.z = z;
            this.key = key;
        }
    }

    private static final class Saved extends SavedData {
        final List<int[]> boxes = new ArrayList<int[]>();
        final Map<String, Integer> counts = new HashMap<String, Integer>();
        final List<String> placedIds = new ArrayList<String>();
        final List<int[]> placedAt = new ArrayList<int[]>();

        static Saved load(CompoundTag tag) {
            Saved saved = new Saved();
            int[] raw = tag.getIntArray("boxes");
            for (int i = 0; i + 5 < raw.length; i += 6) {
                saved.boxes.add(new int[]{raw[i], raw[i + 1], raw[i + 2], raw[i + 3], raw[i + 4], raw[i + 5]});
            }
            CompoundTag countsTag = tag.getCompound("counts");
            for (String key : countsTag.getAllKeys()) saved.counts.put(key, Integer.valueOf(countsTag.getInt(key)));
            ListTag placed = tag.getList("placed", 10);
            for (int i = 0; i < placed.size(); i++) {
                CompoundTag spot = placed.getCompound(i);
                saved.placedIds.add(spot.getString("id"));
                saved.placedAt.add(new int[]{spot.getInt("x"), spot.getInt("y"), spot.getInt("z")});
            }
            return saved;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            int[] raw = new int[boxes.size() * 6];
            for (int i = 0; i < boxes.size(); i++) System.arraycopy(boxes.get(i), 0, raw, i * 6, 6);
            tag.putIntArray("boxes", raw);
            CompoundTag countsTag = new CompoundTag();
            for (Map.Entry<String, Integer> entry : counts.entrySet()) countsTag.putInt(entry.getKey(), entry.getValue().intValue());
            tag.put("counts", countsTag);
            ListTag placed = new ListTag();
            for (int i = 0; i < placedIds.size() && i < placedAt.size(); i++) {
                int[] at = placedAt.get(i);
                CompoundTag spot = new CompoundTag();
                spot.putString("id", placedIds.get(i));
                spot.putInt("x", at[0]);
                spot.putInt("y", at[1]);
                spot.putInt("z", at[2]);
                placed.add(spot);
            }
            tag.put("placed", placed);
            return tag;
        }

        static Saved get(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(Saved::load, Saved::new, "reccomplex");
        }
    }

    private static final class View implements RcWorld {
        final ServerLevel level;
        final String group;
        View(ServerLevel level) {
            this.level = level;
            this.group = WorldKinds.group(level.dimension().location().getPath());
        }
        public long seed() { return level.getSeed(); }
        public int minY() { return level.getMinBuildHeight(); }
        public int maxY() { return level.getMaxBuildHeight(); }
        public int seaLevel() { return level.getSeaLevel(); }
        public String dimension() { return group; }
        public Set<String> dimensionTypes() { return WorldKinds.dimension(level.dimension().location().getPath()); }
        public Set<String> biomeTypes(int x, int z) { return WorldKinds.biomes(biomeName(x, z)); }
        public int surfaceY(int x, int z) {
            int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
            while (y > minY() && isPlant(x, y, z)) y--;
            if (isWater(x, y, z)) {
                while (y + 1 < maxY() && isWater(x, y + 1, z)) y++;
            }
            return y + 1;
        }
        public boolean isReplaceable(int x, int y, int z) {
            BlockState state = level.getBlockState(new BlockPos(x, y, z));
            return state.isAir() || state.getMaterial().isReplaceable();
        }
        public boolean isPlant(int x, int y, int z) {
            BlockState state = level.getBlockState(new BlockPos(x, y, z));
            Block block = state.getBlock();
            return state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS) || state.is(BlockTags.FLOWERS)
                    || state.is(BlockTags.SAPLINGS) || block == Blocks.GRASS || block == Blocks.TALL_GRASS
                    || block == Blocks.FERN || block == Blocks.LARGE_FERN || block == Blocks.VINE || block == Blocks.SNOW;
        }
        public boolean isTerrain(int x, int y, int z) {
            Block block = level.getBlockState(new BlockPos(x, y, z)).getBlock();
            return block == Blocks.STONE || block == Blocks.DIRT || block == Blocks.GRASS_BLOCK || block == Blocks.SAND
                    || block == Blocks.RED_SAND || block == Blocks.GRAVEL || block == Blocks.SANDSTONE
                    || block == Blocks.NETHERRACK || block == Blocks.END_STONE || block == Blocks.DEEPSLATE;
        }
        private boolean isWater(int x, int y, int z) {
            return level.getBlockState(new BlockPos(x, y, z)).getFluidState().is(FluidTags.WATER);
        }
        private String biomeName(int x, int z) {
            Optional<net.minecraft.resources.ResourceKey<net.minecraft.world.level.biome.Biome>> key = level.getUncachedNoiseBiome(x >> 2, 16, z >> 2).unwrapKey();
            return key.isPresent() ? key.get().location().getPath() : "";
        }
        public String surfaceBlock(int x, int z) { return WorldKinds.surface(group, biomeName(x, z)); }
        public String fillerBlock(int x, int z) { return WorldKinds.filler(group, biomeName(x, z)); }
        public String stoneBlock() { return WorldKinds.stone(group); }
        public String blockName(int x, int y, int z) {
            ResourceLocation name = ForgeRegistries.BLOCKS.getKey(level.getBlockState(new BlockPos(x, y, z)).getBlock());
            return name == null ? "minecraft:air" : name.toString();
        }
        public String blockState(int x, int y, int z) {
            return describe(level.getBlockState(new BlockPos(x, y, z)));
        }
        public String tileData(int x, int y, int z) {
            BlockEntity tile = level.getBlockEntity(new BlockPos(x, y, z));
            if (tile == null) return null;
            try {
                CompoundTag tag = tile.saveWithId();
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                net.minecraft.nbt.NbtIo.writeCompressed(tag, bos);
                return java.util.Base64.getEncoder().encodeToString(bos.toByteArray());
            } catch (Exception ex) {
                return null;
            }
        }
        public void putTile(int x, int y, int z, String data) {
            if (data == null || data.length() == 0) return;
            try {
                byte[] raw = java.util.Base64.getDecoder().decode(data);
                CompoundTag tag = net.minecraft.nbt.NbtIo.readCompressed(new java.io.ByteArrayInputStream(raw));
                BlockPos pos = new BlockPos(x, y, z);
                tag.putInt("x", x);
                tag.putInt("y", y);
                tag.putInt("z", z);
                BlockEntity tile = level.getBlockEntity(pos);
                if (tile != null) tile.load(tag);
            } catch (Exception ignored) { }
        }
        public void setBlock(int x, int y, int z, String id, String props) {
            BlockState state = state(id, props);
            if (state != null) level.setBlock(new BlockPos(x, y, z), state, 2);
        }
        public void fillChest(int x, int y, int z, List<RcStack> stacks) {
            BlockEntity tile = level.getBlockEntity(new BlockPos(x, y, z));
            if (!(tile instanceof Container)) return;
            Container inventory = (Container) tile;
            inventory.clearContent();
            for (int i = 0; i < stacks.size() && i < inventory.getContainerSize(); i++) inventory.setItem(i, stack(stacks.get(i)));
        }
        public void setLootTable(int x, int y, int z, String table) {
            if (table == null) return;
            BlockEntity tile = level.getBlockEntity(new BlockPos(x, y, z));
            if (tile instanceof net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity) {
                ((net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity) tile)
                        .setLootTable(new net.minecraft.resources.ResourceLocation(table), level.getRandom().nextLong());
            }
        }
        public void setSign(int x, int y, int z, String[] lines) {
            BlockEntity tile = level.getBlockEntity(new BlockPos(x, y, z));
            if (!(tile instanceof SignBlockEntity)) return;
            SignBlockEntity sign = (SignBlockEntity) tile;
            for (int i = 0; i < 4 && lines != null; i++) {
                sign.setMessage(i, new TextComponent(i < lines.length && lines[i] != null ? lines[i] : ""));
            }
        }
        public void setSpawner(int x, int y, int z, String entityId) {
            BlockEntity tile = level.getBlockEntity(new BlockPos(x, y, z));
            if (!(tile instanceof SpawnerBlockEntity)) return;
            EntityType<?> type = ForgeRegistries.ENTITIES.getValue(new ResourceLocation(entityId));
            if (type != null) ((SpawnerBlockEntity) tile).getSpawner().setEntityId(type);
        }
        public boolean isChunkDone(int chunkX, int chunkZ) {
            LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
            return chunk != null && chunk.getInhabitedTime() > 0;
        }
        public void markChunk(int chunkX, int chunkZ) {
            LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
            if (chunk != null && chunk.getInhabitedTime() <= 0) chunk.setInhabitedTime(1);
        }
        public boolean overlaps(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
            for (int[] box : Saved.get(level).boxes) {
                if (minX <= box[3] && maxX >= box[0] && minY <= box[4] && maxY >= box[1] && minZ <= box[5] && maxZ >= box[2]) return true;
            }
            return false;
        }
        public void markBox(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
            Saved saved = Saved.get(level);
            saved.boxes.add(new int[]{minX, minY, minZ, maxX, maxY, maxZ});
            saved.setDirty();
        }
        public int spawnX() { return level.getSharedSpawnPos().getX(); }
        public int spawnZ() { return level.getSharedSpawnPos().getZ(); }
        public boolean structuresEnabled() {
            return level.getServer().getWorldData().worldGenSettings().generateFeatures();
        }
        public int spawnCount(String id) {
            Integer n = Saved.get(level).counts.get(id);
            return n == null ? 0 : n.intValue();
        }
        public void countSpawn(String id) {
            Saved saved = Saved.get(level);
            Integer n = saved.counts.get(id);
            saved.counts.put(id, Integer.valueOf(n == null ? 1 : n.intValue() + 1));
            saved.setDirty();
        }
        public void markStructure(String id, int x, int y, int z) {
            Saved saved = Saved.get(level);
            saved.placedIds.add(id);
            saved.placedAt.add(new int[]{x, y, z});
            saved.setDirty();
        }
        public int[] nearestStructure(String id, int x, int z) {
            Saved saved = Saved.get(level);
            int[] best = null;
            long bestDist = Long.MAX_VALUE;
            for (int i = 0; i < saved.placedIds.size() && i < saved.placedAt.size(); i++) {
                if (!id.equals(saved.placedIds.get(i))) continue;
                int[] at = saved.placedAt.get(i);
                long dx = (long) at[0] - x;
                long dz = (long) at[2] - z;
                long dist = dx * dx + dz * dz;
                if (dist < bestDist) {
                    bestDist = dist;
                    best = at;
                }
            }
            return best;
        }
        public void loadArea(int minX, int minZ, int maxX, int maxZ) {
            for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
                for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) level.getChunk(cx, cz);
            }
        }
        public void realizeChunk(int chunkX, int chunkZ) {
            level.getChunk(chunkX, chunkZ);
            if (isChunkDone(chunkX, chunkZ)) return;
            Random random = new Random(level.getSeed() ^ (chunkX * 341873128712L) ^ (chunkZ * 132897987541L));
            RcEngine.INSTANCE.generateChunk(this, chunkX, chunkZ, random);
        }
        public int[] structureInChunk(String id, int chunkX, int chunkZ) {
            Saved saved = Saved.get(level);
            for (int i = 0; i < saved.placedIds.size() && i < saved.placedAt.size(); i++) {
                if (!id.equals(saved.placedIds.get(i))) continue;
                int[] at = saved.placedAt.get(i);
                if ((at[0] >> 4) == chunkX && (at[2] >> 4) == chunkZ) return at;
            }
            return null;
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static String describe(BlockState state) {
        ResourceLocation name = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        String id = name == null ? "minecraft:air" : name.toString();
        java.util.Map<Property<?>, Comparable<?>> values = state.getValues();
        if (values.isEmpty()) return id;
        StringBuilder text = new StringBuilder(id).append('[');
        boolean first = true;
        for (java.util.Map.Entry<Property<?>, Comparable<?>> entry : values.entrySet()) {
            if (!first) text.append(',');
            first = false;
            Property property = entry.getKey();
            text.append(property.getName()).append('=').append(property.getName(entry.getValue()));
        }
        return text.append(']').toString();
    }

    private static BlockState state(String id, String props) {
        Block block = ForgeRegistries.BLOCKS.getValue(new ResourceLocation(id));
        if (block == null || (block == Blocks.AIR && !"minecraft:air".equals(id))) return null;
        BlockState state = block.defaultBlockState();
        if (props == null || props.length() == 0) return state;
        StateDefinition<Block, BlockState> definition = block.getStateDefinition();
        String[] parts = props.split(",");
        for (int i = 0; i < parts.length; i++) {
            int eq = parts[i].indexOf('=');
            if (eq <= 0) continue;
            Property<?> property = definition.getProperty(parts[i].substring(0, eq));
            if (property == null) continue;
            state = apply(state, property, parts[i].substring(eq + 1));
        }
        return state;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static BlockState apply(BlockState state, Property property, String value) {
        Optional parsed = property.getValue(value);
        if (!parsed.isPresent()) return state;
        return state.setValue(property, (Comparable) parsed.get());
    }

    private static ItemStack stack(RcStack spec) {
        Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(spec.id));
        if (item == null) item = net.minecraft.world.item.Items.PAPER;
        ItemStack stack = new ItemStack(item, Math.max(1, spec.count));
        if (spec.name != null) stack.setHoverName(new TextComponent(spec.name));
        if (spec.bookPages != null) {
            CompoundTag tag = stack.getOrCreateTag();
            tag.putString("title", spec.name == null ? "Notes" : spec.name);
            tag.putString("author", "Recurrent Complex");
            ListTag pages = new ListTag();
            for (int i = 0; i < spec.bookPages.size(); i++) pages.add(StringTag.valueOf(json(spec.bookPages.get(i))));
            tag.put("pages", pages);
        }
        return stack;
    }

    private static String json(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }
}
