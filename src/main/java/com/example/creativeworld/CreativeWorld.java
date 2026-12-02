package com.example.creativeworld;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

@Mod(value = CreativeWorld.MODID, dist = Dist.DEDICATED_SERVER)
@EventBusSubscriber(modid = CreativeWorld.MODID)
public class CreativeWorld {
    public static final String MODID = "creativeworld";
    private static final String KEY = "creativeworld_backup";

    public static final ResourceKey<Level> CREATIVE_DIM =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath(MODID, "creative"));

    public CreativeWorld() {}

    // ---------------------------------------------------------------- commands
    @SubscribeEvent
    public static void onCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();
        d.register(Commands.literal("tele")
                .then(Commands.literal("create").executes(ctx -> {
                    enter(ctx.getSource().getPlayerOrException());
                    return 1;
                })));
        d.register(Commands.literal("exit").executes(ctx -> {
            exit(ctx.getSource().getPlayerOrException());
            return 1;
        }));
    }

    // ------------------------------------------------------------------- logic
    private static boolean inCreativeWorld(ServerPlayer p) {
        return p.level().dimension().equals(CREATIVE_DIM);
    }

    private static boolean hasBackup(ServerPlayer p) {
        return p.getPersistentData().contains(KEY, Tag.TAG_COMPOUND);
    }

    private static void msg(ServerPlayer p, String text) {
        p.sendSystemMessage(Component.literal(text));
    }

    private static void enter(ServerPlayer p) {
        MinecraftServer server = p.getServer();
        ServerLevel target = server.getLevel(CREATIVE_DIM);
        if (target == null) {
            msg(p, "§cไม่พบโลกสร้างสรรค์ (ตรวจสอบว่าม็อดโหลดครบ)");
            return;
        }
        if (inCreativeWorld(p)) {
            msg(p, "§eคุณอยู่โลกสร้างสรรค์อยู่แล้ว พิมพ์ /exit เพื่อกลับ");
            return;
        }

        // 1) เซฟสถานะเอาชีวิตรอดทั้งหมดลงข้อมูลผู้เล่น (คงอยู่แม้รีสตาร์ทเซิร์ฟ)
        CompoundTag b = new CompoundTag();
        b.put("inv", p.getInventory().save(new ListTag()));
        b.putString("dim", p.level().dimension().location().toString());
        b.putDouble("x", p.getX());
        b.putDouble("y", p.getY());
        b.putDouble("z", p.getZ());
        b.putFloat("yRot", p.getYRot());
        b.putFloat("xRot", p.getXRot());
        b.putString("mode", p.gameMode.getGameModeForPlayer().getName());
        b.putInt("xpLevel", p.experienceLevel);
        b.putFloat("xpProgress", p.experienceProgress);
        b.putInt("xpTotal", p.totalExperience);
        b.putFloat("health", p.getHealth());
        b.putInt("food", p.getFoodData().getFoodLevel());
        b.putFloat("sat", p.getFoodData().getSaturationLevel());
        p.getPersistentData().put(KEY, b);

        // 2) ล้างตัว
        p.getInventory().clearContent();
        p.setExperienceLevels(0);
        p.setExperiencePoints(0);
        p.removeAllEffects();
        p.clearFire();
        p.setHealth(p.getMaxHealth());
        p.getFoodData().setFoodLevel(20);

        // 3) วาร์ป + ครีเอทีฟ
        p.teleportTo(target, 0.5, -60, 0.5, p.getYRot(), p.getXRot());
        p.setGameMode(GameType.CREATIVE);
        msg(p, "§aเข้าสู่โลกสร้างสรรค์แล้ว! ของในตัวถูกเก็บไว้ปลอดภัย พิมพ์ §e/exit§a เพื่อกลับ");
    }

    private static void exit(ServerPlayer p) {
        if (!inCreativeWorld(p) && !hasBackup(p)) {
            msg(p, "§cคุณไม่ได้อยู่โลกสร้างสรรค์");
            return;
        }
        restore(p);
        msg(p, "§aกลับสู่โลกเอาชีวิตรอดแล้ว");
    }

    private static void restore(ServerPlayer p) {
        MinecraftServer server = p.getServer();
        p.getInventory().clearContent(); // กันของจากโลกสร้างสรรค์หลุดออกมา

        if (!hasBackup(p)) { // ไม่มีข้อมูลเก่า -> ส่งไปจุดเกิดโอเวอร์เวิลด์
            ServerLevel ow = server.overworld();
            BlockPos s = ow.getSharedSpawnPos();
            p.teleportTo(ow, s.getX() + 0.5, s.getY(), s.getZ() + 0.5, 0, 0);
            p.setGameMode(GameType.SURVIVAL);
            return;
        }

        CompoundTag b = p.getPersistentData().getCompound(KEY);
        p.getInventory().load(b.getList("inv", Tag.TAG_COMPOUND));

        ServerLevel dest = server.getLevel(ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.parse(b.getString("dim"))));
        double x = b.getDouble("x"), y = b.getDouble("y"), z = b.getDouble("z");
        if (dest == null) {
            dest = server.overworld();
            BlockPos s = dest.getSharedSpawnPos();
            x = s.getX() + 0.5; y = s.getY(); z = s.getZ() + 0.5;
        }
        p.teleportTo(dest, x, y, z, b.getFloat("yRot"), b.getFloat("xRot"));
        p.setGameMode(GameType.byName(b.getString("mode"), GameType.SURVIVAL));

        p.removeAllEffects();
        p.clearFire();
        p.setExperienceLevels(b.getInt("xpLevel"));
        p.experienceProgress = b.getFloat("xpProgress");
        p.totalExperience = b.getInt("xpTotal");
        p.setHealth(Math.max(1f, b.getFloat("health")));
        p.getFoodData().setFoodLevel(b.getInt("food"));
        p.getFoodData().setSaturation(b.getFloat("sat"));

        p.getPersistentData().remove(KEY);
    }

    // ------------------------------------------------------------------ events
    /** เข้าเกมมาให้อยู่โลกสร้างสรรค์ต่อ แล้วให้กด /exit เอง */
    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        if (inCreativeWorld(p)) {
            p.setGameMode(GameType.CREATIVE); // กัน force-gamemode
            msg(p, "§eคุณยังอยู่ในโลกสร้างสรรค์ พิมพ์ §a/exit§e เพื่อกลับโลกเอาชีวิตรอด");
        } else if (hasBackup(p)) {
            restore(p); // กรณีโลกสร้างสรรค์หายไป
        }
    }

    /** ตายแล้วข้อมูลสำรองต้องไม่หาย */
    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone e) {
        CompoundTag old = e.getOriginal().getPersistentData();
        if (old.contains(KEY, Tag.TAG_COMPOUND)) {
            e.getEntity().getPersistentData().put(KEY, old.getCompound(KEY).copy());
        }
    }

    /** ตกเหวตายในโลกสร้างสรรค์ -> คืนของ/โหมดเดิมให้เลย */
    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent e) {
        if (e.getEntity() instanceof ServerPlayer p && hasBackup(p)) restore(p);
    }

    /** กันเอาของลักลอบผ่าน Ender Chest */
    @SubscribeEvent
    public static void onRightClick(PlayerInteractEvent.RightClickBlock e) {
        if (e.getLevel().dimension().equals(CREATIVE_DIM)
                && e.getLevel().getBlockState(e.getPos()).is(Blocks.ENDER_CHEST)) {
            e.setCanceled(true);
        }
    }
}
