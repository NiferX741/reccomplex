package ivorius.reccomplex;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.command.CommandSource;
import net.minecraft.command.Commands;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.CompoundNBT;
import net.minecraft.network.PacketBuffer;
import net.minecraft.nbt.ListNBT;
import net.minecraft.nbt.StringNBT;
import net.minecraft.state.Property;
import net.minecraft.state.StateContainer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tileentity.MobSpawnerTileEntity;
import net.minecraft.tileentity.SignTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MutableBoundingBox;
import net.minecraft.util.math.SectionPos;
import net.minecraft.util.math.vector.Vector3d;
import net.minecraft.world.gen.feature.structure.Structure;
import net.minecraft.world.gen.feature.structure.StructureStart;
import net.minecraft.util.text.IFormattableTextComponent;
import net.minecraft.util.text.StringTextComponent;
import net.minecraft.util.text.TextComponentUtils;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.util.text.TranslationTextComponent;
import net.minecraft.util.text.event.ClickEvent;
import net.minecraft.util.text.event.HoverEvent;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.gen.Heightmap;
import net.minecraft.world.server.ServerWorld;
import net.minecraft.world.storage.WorldSavedData;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.network.NetworkEvent;
import net.minecraftforge.fml.network.NetworkRegistry;
import net.minecraftforge.fml.network.PacketDistributor;
import net.minecraftforge.fml.network.simple.SimpleChannel;
import net.minecraftforge.fml.event.server.FMLServerStartingEvent;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

@Mod("reccomplex")
public class RecurrentComplex {
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(new ResourceLocation("reccomplex", "edit"), () -> "1", "1"::equals, "1"::equals);
    private static final SimpleCommandExceptionType LOCATE_FAILED = new SimpleCommandExceptionType(new TranslationTextComponent("commands.locate.failed"));
    private static final ArrayDeque<Pending> QUEUE = new ArrayDeque<Pending>();
    private static final Set<String> PENDING = new HashSet<String>();

    public RecurrentComplex() {
        MinecraftForge.EVENT_BUS.addListener(this::onServerStart);
        MinecraftForge.EVENT_BUS.register(this);
        CHANNEL.registerMessage(0, EditMsg.class, EditMsg::encode, EditMsg::decode, EditMsg::handle);
    }

    private void onServerStart(FMLServerStartingEvent event) {
        RcEngine.INSTANCE.load(RecurrentComplex.class, FMLPaths.CONFIGDIR.get().toFile());
    }

    @SubscribeEvent
    public void onChunk(ChunkEvent.Load event) {
        if (!(event.getWorld() instanceof ServerWorld)) return;
        ServerWorld world = (ServerWorld) event.getWorld();
        if (world.isClientSide()) return;
        if (!(event.getChunk() instanceof Chunk)) return;
        Chunk chunk = (Chunk) event.getChunk();
        if (!chunk.getStatus().isOrAfter(ChunkStatus.FULL)) return;
        if (chunk.getInhabitedTime() > 0) return;
        String key = world.dimension().location() + ":" + chunk.getPos().x + ":" + chunk.getPos().z;
        if (!PENDING.add(key)) return;
        QUEUE.add(new Pending(world.dimension().location().toString(), chunk.getPos().x, chunk.getPos().z, key));
    }

    @SubscribeEvent
    public void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.side.isClient()) return;
        if (QUEUE.isEmpty()) return;
        net.minecraft.server.MinecraftServer server = net.minecraftforge.fml.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        int budget = 2;
        while (budget-- > 0 && !QUEUE.isEmpty()) {
            Pending pending = QUEUE.poll();
            ServerWorld world = null;
            for (ServerWorld candidate : server.getAllLevels()) {
                if (candidate.dimension().location().toString().equals(pending.dimension)) {
                    world = candidate;
                    break;
                }
            }
            if (world == null) {
                PENDING.remove(pending.key);
                continue;
            }
            Chunk chunk = world.getChunkSource().getChunkNow(pending.x, pending.z);
            if (chunk == null || !chunk.getStatus().isOrAfter(ChunkStatus.FULL)) {
                PENDING.remove(pending.key);
                continue;
            }
            Random random = new Random(world.getSeed() ^ (pending.x * 341873128712L) ^ (pending.z * 132897987541L));
            View view = new View(world, chunk);
            RcEngine.INSTANCE.generateChunk(view, pending.x, pending.z, random);
            int[] village = villageBox(world, pending.x, pending.z);
            if (village != null) RcEngine.INSTANCE.decorateVillage(view, village[0], village[1], village[2], village[3], random);
            PENDING.remove(pending.key);
        }
    }

    @SubscribeEvent
    public void onCommands(RegisterCommandsEvent event) {
        LiteralArgumentBuilder<CommandSource> root = Commands.literal("rc").requires(source -> source.hasPermission(2));
        root.then(Commands.literal("list").executes(ctx -> list(ctx.getSource())));
        root.then(Commands.literal("reload").executes(ctx -> {
            RcEngine.INSTANCE.load(RecurrentComplex.class, FMLPaths.CONFIGDIR.get().toFile());
            registerLocate(ctx.getSource().getServer().getCommands().getDispatcher());
            ctx.getSource().sendSuccess(new StringTextComponent("Recurrent Complex reloaded: " + RcEngine.INSTANCE.structureCount() + " structures"), true);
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

    private static void registerLocate(CommandDispatcher<CommandSource> dispatcher) {
        CommandNode<CommandSource> locate = dispatcher.getRoot().getChild("locate");
        LiteralArgumentBuilder<CommandSource> branch = Commands.literal("locate");
        boolean added = false;
        for (String id : RcEngine.INSTANCE.ids()) {
            if (id.indexOf(' ') >= 0) continue;
            added |= addLocate(branch, locate, id, id);
            added |= addLocate(branch, locate, "reccomplex:" + id, id);
        }
        if (added) dispatcher.register(branch);
    }

    private static boolean addLocate(LiteralArgumentBuilder<CommandSource> branch, CommandNode<CommandSource> parent, String literal, String id) {
        if (parent != null && parent.getChild(literal) != null) return false;
        final String structureId = id;
        branch.then(Commands.literal(literal).executes(ctx -> locateAt(ctx.getSource(), structureId)));
        return true;
    }

    private static int locateAt(CommandSource source, String id) throws CommandSyntaxException {
        BlockPos origin = new BlockPos(source.getPosition());
        int[] found = RcEngine.INSTANCE.locate(new View(source.getLevel(), null), id, origin.getX(), origin.getZ());
        if (found == null) throw LOCATE_FAILED.create();
        int distance = (int) Math.sqrt((found[0] - origin.getX()) * (double) (found[0] - origin.getX()) + (found[2] - origin.getZ()) * (double) (found[2] - origin.getZ()));
        IFormattableTextComponent coords = TextComponentUtils.wrapInSquareBrackets(new TranslationTextComponent("chat.coordinates", Integer.valueOf(found[0]), Integer.valueOf(found[1]), Integer.valueOf(found[2]))).withStyle(style -> style.withColor(TextFormatting.GREEN).withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, "/tp @s " + found[0] + " " + found[1] + " " + found[2])).withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new TranslationTextComponent("chat.coordinates.tooltip"))));
        source.sendSuccess(new TranslationTextComponent("commands.locate.success", "reccomplex:" + id, coords, Integer.valueOf(distance)), false);
        return distance;
    }

    private static void editor(LiteralArgumentBuilder<CommandSource> root) {
        root.then(Commands.literal("select")
                .then(Commands.literal("clear").executes(ctx -> act(ctx.getSource(), "clear", 0, 0, 0)))
                .then(Commands.literal("get").executes(ctx -> act(ctx.getSource(), "get", 0, 0, 0)))
                .then(point("point1")).then(point("point2")).then(point("both")));
        root.then(Commands.literal("copy").executes(ctx -> {
            ServerPlayerEntity player = player(ctx.getSource());
            if (player == null) return 0;
            return reply(ctx.getSource(), RcEdit.copy(new View(player.getLevel(), null), player.getUUID().toString()));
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
        root.then(Commands.literal("exportschematic").executes(ctx -> export(ctx.getSource(), null))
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

    private static LiteralArgumentBuilder<CommandSource> point(String mode) {
        return Commands.literal(mode).executes(ctx -> {
            ServerPlayerEntity player = player(ctx.getSource());
            if (player == null) return 0;
            BlockPos pos = player.blockPosition();
            return reply(ctx.getSource(), RcEdit.select(player.getUUID().toString(), mode, pos.getX(), pos.getY(), pos.getZ()));
        }).then(Commands.argument("x", StringArgumentType.word()).then(Commands.argument("y", StringArgumentType.word()).then(Commands.argument("z", StringArgumentType.word()).executes(ctx -> {
            ServerPlayerEntity player = player(ctx.getSource());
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

    private static int act(CommandSource source, String mode, int x, int y, int z) {
        ServerPlayerEntity player = player(source);
        if (player == null) return 0;
        return reply(source, RcEdit.select(player.getUUID().toString(), mode, x, y, z));
    }

    private static int paste(CommandSource source, String xs, String ys, String zs, int turns, boolean mirror) {
        ServerPlayerEntity player = player(source);
        if (player == null) return 0;
        BlockPos pos = player.blockPosition();
        try {
            int x = xs == null ? pos.getX() : RcEdit.coord(xs, pos.getX());
            int y = ys == null ? pos.getY() : RcEdit.coord(ys, pos.getY());
            int z = zs == null ? pos.getZ() : RcEdit.coord(zs, pos.getZ());
            return reply(source, RcEdit.paste(new View(player.getLevel(), null), player.getUUID().toString(), x, y, z, turns, mirror));
        } catch (NumberFormatException ex) {
            return reply(source, "Coordonnée illisible.");
        }
    }

    private static int export(CommandSource source, String name) {
        ServerPlayerEntity player = player(source);
        if (player == null) return 0;
        if (name == null) name = "selection";
        return reply(source, RcEdit.exportSchematic(FMLPaths.CONFIGDIR.get().toFile(), new View(player.getLevel(), null), player.getUUID().toString(), name));
    }

    private static int importAt(CommandSource source, String xs, String ys, String zs, String name) {
        ServerPlayerEntity player = player(source);
        if (player == null) return 0;
        BlockPos pos = player.blockPosition();
        try {
            int x = RcEdit.coord(xs, pos.getX());
            int y = RcEdit.coord(ys, pos.getY());
            int z = RcEdit.coord(zs, pos.getZ());
            return reply(source, RcEdit.importSchematic(FMLPaths.CONFIGDIR.get().toFile(), new View(player.getLevel(), null), name, x, y, z));
        } catch (NumberFormatException ex) {
            return reply(source, "Coordonnée illisible.");
        }
    }

    private static int edit(CommandSource source, String id) {
        ServerPlayerEntity player = player(source);
        if (player == null) return 0;
        if (id != null) RcEdit.name(player.getUUID().toString(), id);
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new EditMsg(RcEdit.form(player.getUUID().toString())));
        return reply(source, "Éditeur ouvert.");
    }

    private static ServerPlayerEntity player(CommandSource source) {
        if (source.getEntity() instanceof ServerPlayerEntity) return (ServerPlayerEntity) source.getEntity();
        source.sendSuccess(new StringTextComponent("Commande réservée à un joueur."), false);
        return null;
    }

    private static int reply(CommandSource source, String text) {
        source.sendSuccess(new StringTextComponent(text), false);
        return 1;
    }

    private static CompletableFuture<Suggestions> schematics(com.mojang.brigadier.context.CommandContext<CommandSource> ctx, SuggestionsBuilder builder) {
        String rest = builder.getRemaining().toLowerCase();
        for (String name : RcEdit.schematicNames(FMLPaths.CONFIGDIR.get().toFile())) {
            if (name.toLowerCase().startsWith(rest)) builder.suggest(name);
        }
        return builder.buildFuture();
    }

    public static void sendEdit(String text) {
        CHANNEL.send(PacketDistributor.SERVER.noArg(), new EditMsg(text));
    }

    private static void onEdit(ServerPlayerEntity player, String text) {
        BlockPos pos = player.blockPosition();
        String reply = RcEdit.apply(new View(player.getLevel(), null), FMLPaths.CONFIGDIR.get().toFile(), player.getUUID().toString(), text, pos.getX(), pos.getY(), pos.getZ());
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new EditMsg(reply));
    }

    public static final class EditMsg {
        final String text;
        public EditMsg(String text) { this.text = text == null ? "" : text; }
        public static void encode(EditMsg msg, PacketBuffer buf) { buf.writeUtf(msg.text); }
        public static EditMsg decode(PacketBuffer buf) { return new EditMsg(buf.readUtf()); }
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

    private static int[] villageBox(ServerWorld world, int chunkX, int chunkZ) {
        Iterator<? extends StructureStart<?>> starts = world.structureFeatureManager()
                .startsForFeature(SectionPos.of(chunkX, 0, chunkZ), Structure.VILLAGE).iterator();
        while (starts.hasNext()) {
            StructureStart<?> start = starts.next();
            if (start == null || !start.isValid()) continue;
            if (start.getChunkX() != chunkX || start.getChunkZ() != chunkZ) continue;
            MutableBoundingBox box = start.getBoundingBox();
            if (box == null) continue;
            return new int[]{Math.min(box.x0, box.x1), Math.min(box.z0, box.z1), Math.max(box.x0, box.x1), Math.max(box.z0, box.z1)};
        }
        return null;
    }

    private static int list(CommandSource source) {
        List<String> ids = RcEngine.INSTANCE.ids();
        source.sendSuccess(new StringTextComponent("Structures: " + ids.size()), false);
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) {
            if (line.length() > 0) line.append(", ");
            line.append(ids.get(i));
            if (line.length() > 180) {
                source.sendSuccess(new StringTextComponent(line.toString()), false);
                line.setLength(0);
            }
        }
        if (line.length() > 0) source.sendSuccess(new StringTextComponent(line.toString()), false);
        return ids.size();
    }

    private static int[] look(CommandSource source) {
        int stepX = 0;
        int stepZ = 1;
        net.minecraft.entity.Entity entity = source.getEntity();
        if (entity != null) {
            net.minecraft.util.Direction facing = entity.getDirection();
            stepX = facing.getStepX();
            stepZ = facing.getStepZ();
        }
        Vector3d pos = source.getPosition();
        return new int[]{(int) Math.floor(pos.x), (int) Math.floor(pos.y), (int) Math.floor(pos.z), stepX, stepZ};
    }

    private static int front(CommandSource source, String id) {
        if (id != null && !RcEngine.INSTANCE.known(id)) {
            source.sendSuccess(new StringTextComponent("Structure inconnue " + id), false);
            return 0;
        }
        int[] at = look(source);
        ServerWorld world = source.getLevel();
        View view = new View(world, null);
        java.util.Random random = world.random;
        if (id != null) {
            boolean placed = RcEngine.INSTANCE.spawnAhead(view, id, at[0], at[1], at[2], at[3], at[4], random);
            source.sendSuccess(new StringTextComponent(placed ? id + " posée devant toi." : "Impossible de poser " + id), true);
            return placed ? 1 : 0;
        }
        int count = RcEngine.INSTANCE.spawnRow(view, at[0], at[1], at[2], at[3], at[4], random);
        source.sendSuccess(new StringTextComponent(count + " structures posées devant toi."), true);
        return count;
    }

    private static int spawn(CommandSource source, String id, int x, int y, int z) {
        if (!RcEngine.INSTANCE.known(id)) {
            source.sendSuccess(new StringTextComponent("Unknown structure " + id), false);
            return 0;
        }
        ServerWorld world = source.getLevel();
        Vector3d pos = source.getPosition();
        boolean here = x == Integer.MIN_VALUE;
        int px = here ? (int) Math.floor(pos.x) : x;
        int py = here ? (int) Math.floor(pos.y) : y;
        int pz = here ? (int) Math.floor(pos.z) : z;
        boolean placed = RcEngine.INSTANCE.spawn(new View(world, null), id, px, py, pz, world.random, here);
        source.sendSuccess(new StringTextComponent(placed ? "Spawned " + id : "Could not spawn " + id), true);
        return placed ? 1 : 0;
    }

    private static CompletableFuture<Suggestions> suggest(com.mojang.brigadier.context.CommandContext<CommandSource> ctx, SuggestionsBuilder builder) {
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

    private static final class Saved extends WorldSavedData {
        final List<int[]> boxes = new ArrayList<int[]>();
        final Map<String, Integer> counts = new HashMap<String, Integer>();
        final List<String> placedIds = new ArrayList<String>();
        final List<int[]> placedAt = new ArrayList<int[]>();

        Saved() { super("reccomplex"); }

        static Saved get(ServerWorld world) {
            return world.getDataStorage().computeIfAbsent(Saved::new, "reccomplex");
        }

        @Override
        public void load(CompoundNBT tag) {
            boxes.clear();
            int[] raw = tag.getIntArray("boxes");
            for (int i = 0; i + 5 < raw.length; i += 6) {
                boxes.add(new int[]{raw[i], raw[i + 1], raw[i + 2], raw[i + 3], raw[i + 4], raw[i + 5]});
            }
            counts.clear();
            CompoundNBT countsTag = tag.getCompound("counts");
            for (String key : countsTag.getAllKeys()) counts.put(key, Integer.valueOf(countsTag.getInt(key)));
            placedIds.clear();
            placedAt.clear();
            ListNBT placed = tag.getList("placed", 10);
            for (int i = 0; i < placed.size(); i++) {
                CompoundNBT spot = placed.getCompound(i);
                placedIds.add(spot.getString("id"));
                placedAt.add(new int[]{spot.getInt("x"), spot.getInt("y"), spot.getInt("z")});
            }
        }

        @Override
        public CompoundNBT save(CompoundNBT tag) {
            int[] raw = new int[boxes.size() * 6];
            for (int i = 0; i < boxes.size(); i++) System.arraycopy(boxes.get(i), 0, raw, i * 6, 6);
            tag.putIntArray("boxes", raw);
            CompoundNBT countsTag = new CompoundNBT();
            for (Map.Entry<String, Integer> entry : counts.entrySet()) countsTag.putInt(entry.getKey(), entry.getValue().intValue());
            tag.put("counts", countsTag);
            ListNBT placed = new ListNBT();
            for (int i = 0; i < placedIds.size() && i < placedAt.size(); i++) {
                int[] at = placedAt.get(i);
                CompoundNBT spot = new CompoundNBT();
                spot.putString("id", placedIds.get(i));
                spot.putInt("x", at[0]);
                spot.putInt("y", at[1]);
                spot.putInt("z", at[2]);
                placed.add(spot);
            }
            tag.put("placed", placed);
            return tag;
        }
    }

    private static final class View implements RcWorld {
        final ServerWorld world;
        final String group;
        final String biomeAtSpawn;
        View(ServerWorld world, Chunk ignored) {
            this.world = world;
            this.group = WorldKinds.group(world.dimension().location().getPath());
            this.biomeAtSpawn = "";
        }

        public long seed() { return world.getSeed(); }
        public int minY() { return 0; }
        public int maxY() { return 256; }
        public int seaLevel() { return world.getSeaLevel(); }
        public String dimension() { return group; }
        public Set<String> dimensionTypes() { return WorldKinds.dimension(world.dimension().location().getPath()); }
        public Set<String> biomeTypes(int x, int z) {
            Biome biome = world.getChunkSource().getGenerator().getBiomeSource().getNoiseBiome(x >> 2, 16, z >> 2);
            ResourceLocation name = biome.getRegistryName();
            return WorldKinds.biomes(name == null ? "" : name.getPath());
        }
        public int surfaceY(int x, int z) {
            int y = columnHeight(x, z);
            while (y > 0 && isPlant(x, y, z)) y--;
            if (isWater(x, y, z)) {
                while (y + 1 < maxY() && isWater(x, y + 1, z)) y++;
            }
            return y + 1;
        }
        private int columnHeight(int x, int z) {
            Chunk column = world.getChunkSource().getChunk(x >> 4, z >> 4, false);
            if (column != null) return column.getHeight(Heightmap.Type.WORLD_SURFACE, x, z);
            return world.getChunkSource().getGenerator().getBaseHeight(x, z, Heightmap.Type.WORLD_SURFACE_WG);
        }
        private BlockState stateAt(int x, int y, int z) {
            if (world.getChunkSource().getChunk(x >> 4, z >> 4, false) == null) return Blocks.AIR.defaultBlockState();
            return world.getBlockState(new BlockPos(x, y, z));
        }
        public boolean isReplaceable(int x, int y, int z) {
            BlockState state = stateAt(x, y, z);
            return state.isAir() || state.getMaterial().isReplaceable();
        }
        public boolean isPlant(int x, int y, int z) {
            BlockState state = stateAt(x, y, z);
            Block block = state.getBlock();
            return state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS) || state.is(BlockTags.FLOWERS)
                    || state.is(BlockTags.SAPLINGS) || block == Blocks.GRASS || block == Blocks.TALL_GRASS
                    || block == Blocks.FERN || block == Blocks.LARGE_FERN || block == Blocks.VINE || block == Blocks.SNOW;
        }
        public boolean isTerrain(int x, int y, int z) {
            Block block = stateAt(x, y, z).getBlock();
            return block == Blocks.STONE || block == Blocks.DIRT || block == Blocks.GRASS_BLOCK || block == Blocks.SAND
                    || block == Blocks.RED_SAND || block == Blocks.GRAVEL || block == Blocks.SANDSTONE
                    || block == Blocks.NETHERRACK || block == Blocks.END_STONE;
        }
        private boolean isWater(int x, int y, int z) {
            return stateAt(x, y, z).getFluidState().is(FluidTags.WATER);
        }
        private String biomeName(int x, int z) {
            Biome biome = world.getChunkSource().getGenerator().getBiomeSource().getNoiseBiome(x >> 2, 16, z >> 2);
            ResourceLocation name = biome.getRegistryName();
            return name == null ? "" : name.getPath();
        }
        public String surfaceBlock(int x, int z) { return WorldKinds.surface(group, biomeName(x, z)); }
        public String fillerBlock(int x, int z) { return WorldKinds.filler(group, biomeName(x, z)); }
        public String stoneBlock() { return WorldKinds.stone(group); }
        public String blockName(int x, int y, int z) {
            ResourceLocation name = stateAt(x, y, z).getBlock().getRegistryName();
            return name == null ? "minecraft:air" : name.toString();
        }
        public String blockState(int x, int y, int z) {
            return describe(stateAt(x, y, z));
        }
        public String tileData(int x, int y, int z) {
            if (world.getChunkSource().getChunk(x >> 4, z >> 4, false) == null) return null;
            TileEntity tile = world.getBlockEntity(new BlockPos(x, y, z));
            if (tile == null) return null;
            try {
                CompoundNBT tag = tile.save(new CompoundNBT());
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                net.minecraft.nbt.CompressedStreamTools.writeCompressed(tag, bos);
                return java.util.Base64.getEncoder().encodeToString(bos.toByteArray());
            } catch (Exception ex) {
                return null;
            }
        }
        public void putTile(int x, int y, int z, String data) {
            if (data == null || data.length() == 0) return;
            if (world.getChunkSource().getChunk(x >> 4, z >> 4, false) == null) return;
            try {
                byte[] raw = java.util.Base64.getDecoder().decode(data);
                CompoundNBT tag = net.minecraft.nbt.CompressedStreamTools.readCompressed(new java.io.ByteArrayInputStream(raw));
                BlockPos pos = new BlockPos(x, y, z);
                tag.putInt("x", x);
                tag.putInt("y", y);
                tag.putInt("z", z);
                TileEntity tile = world.getBlockEntity(pos);
                if (tile != null) tile.load(world.getBlockState(pos), tag);
            } catch (Exception ignored) { }
        }
        public void setBlock(int x, int y, int z, String id, String props) {
            BlockState state = state(id, props);
            if (state == null) return;
            if (world.getChunkSource().getChunk(x >> 4, z >> 4, false) == null) return;
            world.setBlock(new BlockPos(x, y, z), state, 2);
        }
        public void fillChest(int x, int y, int z, List<RcStack> stacks) {
            if (world.getChunkSource().getChunk(x >> 4, z >> 4, false) == null) return;
            TileEntity tile = world.getBlockEntity(new BlockPos(x, y, z));
            if (!(tile instanceof IInventory)) return;
            IInventory inventory = (IInventory) tile;
            inventory.clearContent();
            for (int i = 0; i < stacks.size() && i < inventory.getContainerSize(); i++) {
                inventory.setItem(i, stack(stacks.get(i)));
            }
        }
        public void setLootTable(int x, int y, int z, String table) {
            if (table == null || world.getChunkSource().getChunk(x >> 4, z >> 4, false) == null) return;
            TileEntity tile = world.getBlockEntity(new BlockPos(x, y, z));
            if (tile instanceof net.minecraft.tileentity.LockableLootTileEntity) {
                ((net.minecraft.tileentity.LockableLootTileEntity) tile).setLootTable(new ResourceLocation(table), world.random.nextLong());
            }
        }
        public void setSign(int x, int y, int z, String[] lines) {
            if (world.getChunkSource().getChunk(x >> 4, z >> 4, false) == null) return;
            TileEntity tile = world.getBlockEntity(new BlockPos(x, y, z));
            if (!(tile instanceof SignTileEntity)) return;
            SignTileEntity sign = (SignTileEntity) tile;
            for (int i = 0; i < 4 && lines != null; i++) {
                sign.setMessage(i, new StringTextComponent(i < lines.length && lines[i] != null ? lines[i] : ""));
            }
        }
        public void setSpawner(int x, int y, int z, String entityId) {
            if (world.getChunkSource().getChunk(x >> 4, z >> 4, false) == null) return;
            TileEntity tile = world.getBlockEntity(new BlockPos(x, y, z));
            if (!(tile instanceof MobSpawnerTileEntity)) return;
            EntityType<?> type = ForgeRegistries.ENTITIES.getValue(new ResourceLocation(entityId));
            if (type == null) return;
            ((MobSpawnerTileEntity) tile).getSpawner().setEntityId(type);
        }
        public boolean isChunkDone(int chunkX, int chunkZ) {
            Chunk chunk = world.getChunkSource().getChunkNow(chunkX, chunkZ);
            return chunk != null && chunk.getInhabitedTime() > 0;
        }
        public void markChunk(int chunkX, int chunkZ) {
            Chunk chunk = world.getChunkSource().getChunkNow(chunkX, chunkZ);
            if (chunk != null && chunk.getInhabitedTime() <= 0) chunk.setInhabitedTime(1);
        }
        public boolean overlaps(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
            for (int[] box : Saved.get(world).boxes) {
                if (minX <= box[3] && maxX >= box[0] && minY <= box[4] && maxY >= box[1] && minZ <= box[5] && maxZ >= box[2]) return true;
            }
            return false;
        }
        public void markBox(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
            Saved saved = Saved.get(world);
            saved.boxes.add(new int[]{minX, minY, minZ, maxX, maxY, maxZ});
            saved.setDirty();
        }
        public int spawnX() { return world.getSharedSpawnPos().getX(); }
        public int spawnZ() { return world.getSharedSpawnPos().getZ(); }
        public boolean structuresEnabled() {
            return world.getServer().getWorldData().worldGenSettings().generateFeatures();
        }
        public int spawnCount(String id) {
            Integer n = Saved.get(world).counts.get(id);
            return n == null ? 0 : n.intValue();
        }
        public void countSpawn(String id) {
            Saved saved = Saved.get(world);
            Integer n = saved.counts.get(id);
            saved.counts.put(id, Integer.valueOf(n == null ? 1 : n.intValue() + 1));
            saved.setDirty();
        }
        public void markStructure(String id, int x, int y, int z) {
            Saved saved = Saved.get(world);
            saved.placedIds.add(id);
            saved.placedAt.add(new int[]{x, y, z});
            saved.setDirty();
        }
        public int[] nearestStructure(String id, int x, int z) {
            Saved saved = Saved.get(world);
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
                for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) world.getChunk(cx, cz);
            }
        }
        public void realizeChunk(int chunkX, int chunkZ) {
            if (world.getChunkSource().getChunk(chunkX, chunkZ, false) == null) return;
            if (isChunkDone(chunkX, chunkZ)) return;
            Random random = new Random(world.getSeed() ^ (chunkX * 341873128712L) ^ (chunkZ * 132897987541L));
            RcEngine.INSTANCE.generateChunk(this, chunkX, chunkZ, random);
        }
        public int[] structureInChunk(String id, int chunkX, int chunkZ) {
            Saved saved = Saved.get(world);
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
        ResourceLocation name = state.getBlock().getRegistryName();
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
        ResourceLocation name = new ResourceLocation(id);
        Block block = ForgeRegistries.BLOCKS.getValue(name);
        if (block == null || (block == Blocks.AIR && !"minecraft:air".equals(id))) {
            if ("minecraft:grass".equals(id)) block = ForgeRegistries.BLOCKS.getValue(new ResourceLocation("minecraft:short_grass"));
            if (block == null || block == Blocks.AIR) return null;
        }
        BlockState state = block.defaultBlockState();
        if (props == null || props.length() == 0) return state;
        StateContainer<Block, BlockState> container = block.getStateDefinition();
        String[] parts = props.split(",");
        for (int i = 0; i < parts.length; i++) {
            int eq = parts[i].indexOf('=');
            if (eq <= 0) continue;
            Property<?> property = container.getProperty(parts[i].substring(0, eq));
            if (property == null) continue;
            state = apply(state, property, parts[i].substring(eq + 1));
        }
        return state;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static BlockState apply(BlockState state, Property property, String value) {
        java.util.Optional parsed = property.getValue(value);
        if (!parsed.isPresent()) return state;
        return state.setValue(property, (Comparable) parsed.get());
    }

    private static ItemStack stack(RcStack spec) {
        Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(spec.id));
        if (item == null) item = net.minecraft.item.Items.PAPER;
        ItemStack stack = new ItemStack(item, Math.max(1, spec.count));
        if (spec.name != null) stack.setHoverName(new StringTextComponent(spec.name));
        if (spec.bookPages != null) {
            CompoundNBT tag = stack.getOrCreateTag();
            tag.putString("title", spec.name == null ? "Notes" : spec.name);
            tag.putString("author", "Recurrent Complex");
            ListNBT pages = new ListNBT();
            for (int i = 0; i < spec.bookPages.size(); i++) pages.add(StringNBT.valueOf(json(spec.bookPages.get(i))));
            tag.put("pages", pages);
        }
        return stack;
    }

    private static String json(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }
}
