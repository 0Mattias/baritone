package baritone;

import org.junit.Test;
import org.objectweb.asm.*;

import java.io.File;
import java.io.InputStream;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Says which of the game's methods are the same in every version. Names and sums only, none of the code. */
public class Probe {

    static final String[] API = System.getProperty("java.io.tmpdir") == null ? null : new String[]{"EnvironmentAttributes", "EnvironmentAttributeMap", "EnvironmentAttributeReader", "EnvironmentAttributeSystem", "BedRule", "DimensionType", "Inventory", "PlayerEquipment", "EntityEquipment", "ChunkPos", "ItemEntity", "FishingHook", "EnderMan", "Abilities", "FoodProperties", "FoodData", "Consumable", "RemotePlayer", "LocalPlayer", "Player", "TickThrottler", "ClientboundSystemChatPacket", "ClientboundSetEntityDataPacket", "ServerboundPlayerCommandPacket", "ServerboundPlayerCommandPacket$Action", "ClientboundBlockChangedAckPacket", "Options", "ClientLevel", "Level", "LevelReader", "EyeOfEnder", "CompoundTag", "BlockStateParser", "WorldBorder", "ColorCollection", "DyedBlockCollection", "ItemStack", "MultiPlayerGameMode", "ServerData", "BlockItem", "TagParser", "ItemParser", "ItemInput"};

    static final String[] CODE = {"LivingEntity", "Entity", "Player", "LocalPlayer", "ClientInput", "KeyboardInput", "FireworkRocketEntity", "FireworkRocketItem", "EnderEyeItem", "EndPortalFrameBlock", "EndPortalBlock", "NetherPortalBlock", "PortalShape", "PortalProcessor", "BaseFireBlock", "FlintAndSteelItem", "BucketItem", "BlockItem", "StandingAndWallBlockItem", "ItemStack", "Item", "Tool", "MultiPlayerGameMode", "BlockBehaviour", "BlockBehaviour$BlockStateBase", "EnderMan", "EnderMan$EndermanFreezeWhenLookedAt", "FishingHook", "FishingRodItem", "BedBlock", "DoorBlock", "FenceGateBlock", "TrapDoorBlock", "LadderBlock", "VineBlock", "ScaffoldingBlock", "FarmBlock", "FarmlandBlock", "CropBlock", "FlowingFluid", "WaterFluid", "LavaFluid", "LiquidBlock", "SnowLayerBlock", "MagmaBlock", "SoulSandBlock", "HoneyBlock", "SlimeBlock", "WebBlock", "StairBlock", "SlabBlock", "CrossCollisionBlock", "FenceBlock", "WallBlock", "IronBarsBlock", "CarpetBlock", "PowderSnowBlock", "ChestBlock", "EnderChestBlock", "BarrelBlock", "ShulkerBoxBlock", "CraftingTableBlock", "TorchBlock", "Inventory", "PlayerEquipment", "InventoryMenu", "AbstractContainerMenu", "Shapes", "VoxelShape", "Mth", "ItemEntity", "FoodData", "Consumable", "EyeOfEnder", "ThrownEnderpearl", "EnderpearlItem", "ShieldItem", "BlocksAttacks", "Minecraft", "HangingSignBlock", "CeilingHangingSignBlock", "RedStoneWireBlock", "Projectile", "ProjectileUtil", "BlockPlaceContext", "UseOnContext", "Block", "FallingBlock", "PointedDripstoneBlock", "SpeleothemBlock", "BaseRailBlock", "ConcretePowderBlock", "FrostedIceBlock", "IceBlock"};

    // this ASM may not know the newest class files. nothing that is read here has changed in them
    static byte[] old(byte[] bytes) {
        if (bytes[7] > 65) bytes[7] = 65;
        return bytes;
    }

    static final String TOLD = "(Entity\\.(move|collide.*|isInWater|update.*Fluid.*|checkInsideBlocks|handlePortal|forceSetRotation|getBlock(Speed|Jump)Factor|setPosRaw|baseTick|calculateViewVector|getLookAngle|getViewVector|isFree|updateSwimming|canSpawnSprintParticle|absSnap.*))|(LivingEntity\\.(travel.*|updateFallFlying.*|aiStep|jump.*|getJump.*|getEffectiveGravity|canGlide.*|onClimbable|handleOnClimbable|getFluidFalling.*|getFriction.*|handleRelative.*|goDownInWater|getFlyingSpeed|calculateFall.*|causeFallDamage|isLookingAtMe|moveInFluid|floatIn.*|tick|baseTick|swing|decreaseAirSupply|canBreatheUnderwater|getAttributeValue))|(Player\\.(travel|getSpeed|getDestroySpeed|tryToStartFallFlying|canGlide|maybeBackOff.*|aiStep|tick|getFlyingSpeed|isStaying.*|hasCorrect.*|updatePlayerPose|canPlayerFit.*|isMobility.*|.*InteractionRange|canInteract.*|isWithin.*|causeFallDamage|jumpFromGround|closeContainer|handleCreative.*|startSleep.*|canEat))|(LocalPlayer\\..*)|(ClientInput\\..*)|(KeyboardInput\\..*)|(FireworkRocketEntity\\.tick)|(FireworkRocketItem\\.use.*)|(EnderEyeItem\\..*)|(EndPortal.*)|(PortalShape\\..*)|(PortalProcessor\\..*)|(NetherPortalBlock\\..*)|(BaseFireBlock\\..*)|(FlintAndSteelItem\\..*)|(BucketItem\\..*)|((Standing.*|)BlockItem\\.(use.*|place.*|canPlace.*|update.*|getPlace.*|must.*))|(MultiPlayerGameMode\\..*)|(EnderMan.*(Stare.*|setTarget|aiStep|canUse|start|tick|teleport|isBeing.*|customServer.*|lambda.*))|(FishingHook\\.(tick|catch.*|retrieve|should.*|calculate.*|.*OpenWater.*))|(FishingRodItem\\..*)|(BedBlock\\..*)|(Farm.*Block\\..*)|(FlowingFluid\\..*)|(WaterFluid\\..*)|(LavaFluid\\..*)|(LiquidBlock\\..*)|(ScaffoldingBlock\\..*)|(LadderBlock\\..*)|(VineBlock\\..*)|(DoorBlock\\..*)|(FenceGateBlock\\..*)|(TrapDoorBlock\\..*)|(ItemStack\\.(getDestroySpeed|isCorrectTool.*|use.*|mineBlock|canBreak.*|canPlace.*|hurt.*))|(Item\\.(use.*|mineBlock|getDestroySpeed|isCorrect.*|canDestroy.*|getPlayerPOV.*))|(Tool\\..*)|(BlockBehaviour.BlockStateBase\\.(getDestroyProgress|getCollisionShape|canBeReplaced|isPathfindable|useItemOn|useWithoutItem|canSurvive|isFaceSturdy))|(BlockBehaviour\\.(getDestroyProgress|canBeReplaced|isPathfindable))|(AbstractContainerMenu\\.(doClick|clicked|canItemQuickReplace|moveItemStackTo|slotsChanged|removed|setCarried|getCarried))|(Inventory\\..*)|(MagmaBlock\\..*)|(FoodData\\..*)|(Consumable\\.(can.*|start.*|consume.*|onConsume))|(BlocksAttacks\\..*)|(ItemEntity\\.(tick|playerTouch))|(Block\\.(isFaceFull|canSupport.*|popResource|updateEntity.*|fallOn|stepOn|pushEntitiesUp))|(ChestBlock\\..*)|(CropBlock\\..*)|(SnowLayerBlock\\..*)|(HangingSign.*)|(CeilingHanging.*)|(PowderSnow.*)|(UseOnContext.*)|(BlockPlaceContext.*)|(ProjectileUtil\\..*)";

    static String shortName(String internal) {
        return internal.substring(internal.lastIndexOf('/') + 1);
    }

    static String desc(String d) {
        StringBuilder b = new StringBuilder("(");
        for (Type t : Type.getArgumentTypes(d)) {
            if (b.length() > 1) b.append(',');
            b.append(shortType(t));
        }
        return b.append(')').append(shortType(Type.getReturnType(d))).toString();
    }

    static String shortType(Type t) {
        String n = t.getClassName();
        return n.substring(n.lastIndexOf('.') + 1);
    }

    static Map<String, byte[]> classes() throws Exception {
        Set<String> want = new HashSet<>(Arrays.asList(API));
        want.addAll(Arrays.asList(CODE));
        Map<String, byte[]> found = new TreeMap<>();
        for (String path : System.getProperty("java.class.path").split(File.pathSeparator)) {
            if (!path.endsWith(".jar")) continue;
            try (ZipFile zip = new ZipFile(path)) {
                for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
                    ZipEntry entry = e.nextElement();
                    String n = entry.getName();
                    if (n.startsWith("net/minecraft/") && n.endsWith(".class") && want.contains(shortName(n.substring(0, n.length() - 6)))) {
                        try (InputStream in = zip.getInputStream(entry)) {
                            found.putIfAbsent(n.substring(0, n.length() - 6), in.readAllBytes());
                        }
                    }
                }
            }
        }
        return found;
    }

    @Test
    public void probe() throws Exception {
        Set<String> shown = new HashSet<>(Arrays.asList(API));
        Set<String> code = new HashSet<>(Arrays.asList(CODE));
        Map<String, byte[]> found = classes();
        System.out.println("@@ found " + found.size());
        for (Map.Entry<String, byte[]> c : found.entrySet()) {
            String name = shortName(c.getKey());
            ClassReader reader = new ClassReader(old(c.getValue()));
            if (shown.contains(name)) {
                System.out.println("@A " + c.getKey() + " < " + reader.getSuperName());
            }
            reader.accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public FieldVisitor visitField(int access, String field, String d, String signature, Object value) {
                    if (shown.contains(name) && (access & Opcodes.ACC_SYNTHETIC) == 0) {
                        System.out.println("@A " + name + "." + field + " : " + shortType(Type.getType(d)) + ((access & Opcodes.ACC_PUBLIC) != 0 ? "" : " -"));
                    }
                    return null;
                }

                @Override
                public MethodVisitor visitMethod(int access, String method, String d, String signature, String[] exceptions) {
                    if (shown.contains(name) && (access & Opcodes.ACC_SYNTHETIC) == 0) {
                        System.out.println("@A " + name + "." + method + desc(d) + ((access & Opcodes.ACC_PUBLIC) != 0 ? "" : " -"));
                    }
                    if (!code.contains(name)) {
                        return null;
                    }
                    StringBuilder sum = new StringBuilder();
                    Set<String> tokens = new TreeSet<>();
                    boolean told = (name + "." + method).matches(TOLD);
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override public void visitInsn(int op) { sum.append(op).append(' '); }
                        @Override public void visitIntInsn(int op, int v) { sum.append(op == Opcodes.NEWARRAY ? "a" : "#" + v).append(' '); if (op != Opcodes.NEWARRAY) tokens.add("" + v); }
                        @Override public void visitVarInsn(int op, int v) { sum.append(op).append(' '); }
                        @Override public void visitTypeInsn(int op, String t) { sum.append(op).append(' '); }
                        @Override public void visitFieldInsn(int op, String o, String n, String fd) { sum.append(op).append('.').append(n).append(' '); tokens.add(n); }
                        @Override public void visitMethodInsn(int op, String o, String n, String md, boolean i) { sum.append(n.startsWith("lambda$") ? "lambda" : n).append(' '); if (!n.startsWith("lambda$")) tokens.add(n); }
                        @Override public void visitInvokeDynamicInsn(String n, String id, Handle h, Object... args) { sum.append("dyn").append(n).append(' '); }
                        @Override public void visitJumpInsn(int op, Label l) { sum.append(op).append(' '); }
                        @Override public void visitLdcInsn(Object v) { sum.append('#').append(v instanceof Type ? "t" : v).append(' '); if (v instanceof Number) tokens.add(v.toString()); }
                        @Override public void visitIincInsn(int v, int i) { sum.append("inc").append(i).append(' '); }
                        @Override public void visitEnd() {
                            if (told) System.out.println("@T " + name + "." + (method.startsWith("lambda$") ? method.replaceAll("\\$\\d+$", "") : method) + "/" + Type.getArgumentTypes(d).length + " " + String.join(" ", tokens));
                            System.out.println("@M " + name + "." + (method.startsWith("lambda$") ? method.replaceAll("\\$\\d+$", "") : method) + "/" + Type.getArgumentTypes(d).length + " " + Integer.toHexString(sum.toString().hashCode()) + " " + sum.length());
                        }
                    };
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
    }
}
