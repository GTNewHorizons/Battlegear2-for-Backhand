package mods.battlegear2;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.IProjectile;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.EntityInteractEvent;
import net.minecraftforge.event.entity.player.PlayerDropsEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import cpw.mods.fml.common.eventhandler.Event;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import mods.battlegear2.api.EnchantmentHelper;
import mods.battlegear2.api.IHandListener;
import mods.battlegear2.api.IOffhandDual;
import mods.battlegear2.api.IOffhandListener;
import mods.battlegear2.api.PlayerEventChild;
import mods.battlegear2.api.core.BattlegearUtils;
import mods.battlegear2.api.core.IBattlePlayer;
import mods.battlegear2.api.heraldry.IFlagHolder;
import mods.battlegear2.api.heraldry.IHeraldryItem;
import mods.battlegear2.api.quiver.IArrowContainer2;
import mods.battlegear2.api.shield.IArrowCatcher;
import mods.battlegear2.api.shield.IShield;
import mods.battlegear2.api.weapons.IExtendedReachWeapon;
import mods.battlegear2.enchantments.BaseEnchantment;
import mods.battlegear2.packet.BattlegearShieldFlashPacket;
import mods.battlegear2.utils.EnumBGAnimations;
import xonin.backhand.api.core.BackhandUtils;
import xonin.backhand.api.core.IOffhandInventory;

public final class BattlemodeHookContainerClass {

    public static final BattlemodeHookContainerClass INSTANCE = new BattlemodeHookContainerClass();

    private BattlemodeHookContainerClass() {}

    private boolean isFake(Entity entity) {
        return entity instanceof FakePlayer;
    }

    /**
     * Cancel the attack if the player reach is lowered by some types of items, or if barehanded Note: Applies to either
     * hands, since item is hotswap before this event for offhand weapons
     *
     * @param event for the player attacking an entity
     */
    @SubscribeEvent
    public void attackEntity(AttackEntityEvent event) {
        if (((IBattlePlayer) event.entityPlayer).battlegear2$getSpecialActionTimer() > 0) {
            event.setCanceled(true);
            return;
        }
        ItemStack mainhand = event.entityPlayer.getCurrentEquippedItem();
        float reachMod = 0;
        if (mainhand == null) reachMod = -2.2F; // Reduce bare hands range
        else if (mainhand.getItem() instanceof ItemBlock) reachMod = -2.1F; // Reduce block in hands range too
        else if (mainhand.getItem() instanceof IExtendedReachWeapon)
            reachMod = ((IExtendedReachWeapon) mainhand.getItem()).getReachModifierInBlocks(mainhand);
        if (reachMod < 0 && reachMod + (event.entityPlayer.capabilities.isCreativeMode ? 5.0F : 4.5F)
                < event.entityPlayer.getDistanceToEntity(event.target)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void playerInteract(PlayerInteractEvent event) {
        if (isFake(event.entityPlayer)) return;
        if (((IBattlePlayer) event.entityPlayer).battlegear2$getSpecialActionTimer() > 0) {
            event.setCanceled(true);
            event.entityPlayer.isSwingInProgress = false;
            // TODO-Backhand-Compat: Is this branch needed?
        } else if (false) {
            if (event.action == PlayerInteractEvent.Action.LEFT_CLICK_BLOCK) { // Left click
                ItemStack mainHandItem = event.entityPlayer.getCurrentEquippedItem();
                if (mainHandItem != null && mainHandItem.getItem() instanceof IHandListener) {
                    PlayerInteractEvent copy = copy(event);
                    copy.useItem = Event.Result.DENY;
                    Event.Result swing = ((IHandListener) mainHandItem.getItem())
                            .onClickBlock(copy, mainHandItem, BackhandUtils.getOffhandItem(event.entityPlayer), false);
                    if (swing != Event.Result.DEFAULT) {
                        event.entityPlayer.isSwingInProgress = false;
                    }
                    if (swing == Event.Result.DENY) {
                        event.setCanceled(true);
                    } else {
                        event.useBlock = copy.useBlock;
                        event.useItem = copy.useItem;
                    }
                }
                // TODO-Backhand-Compat: Is this branch needed?
            } else { // Right click
                ItemStack offhandItem = BackhandUtils.getOffhandItem(event.entityPlayer);
                if (offhandItem == null) {
                    sendOffSwingEvent(event, null, null);
                } else if (BattlegearUtils.usagePriorAttack(offhandItem, event.entityPlayer, true)) {
                    ItemStack mainHandItem = event.entityPlayer.getCurrentEquippedItem();
                    if (mainHandItem == null
                            || !BattlegearUtils.usagePriorAttack(mainHandItem, event.entityPlayer, false)) {
                        event.setCanceled(true);
                    }
                }
            }
        } else if (event.action == PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK) {
            TileEntity tile = event.entityPlayer.worldObj.getTileEntity(event.x, event.y, event.z);
            if (tile != null && tile instanceof IFlagHolder) {
                ItemStack mainHandItem = event.entityPlayer.getCurrentEquippedItem();
                if (mainHandItem == null) {
                    if (!event.entityPlayer.worldObj.isRemote) {
                        List<ItemStack> flags = ((IFlagHolder) tile).getFlags();
                        if (flags.size() > 0) {
                            ItemStack flag = flags.remove(flags.size() - 1);
                            event.entityPlayer.inventory
                                    .setInventorySlotContents(event.entityPlayer.inventory.currentItem, flag);
                            event.entityPlayer.worldObj.markBlockForUpdate(event.x, event.y, event.z);
                        }
                    }
                } else if (mainHandItem.getItem() instanceof IHeraldryItem) {
                    if (event.entityPlayer.worldObj.isRemote) {
                        event.useItem = Event.Result.DENY;
                    } else if (((IFlagHolder) tile).addFlag(mainHandItem)) {
                        if (!event.entityPlayer.capabilities.isCreativeMode) {
                            event.entityPlayer.inventory.decrStackSize(event.entityPlayer.inventory.currentItem, 1);
                        }
                        event.entityPlayer.worldObj.markBlockForUpdate(event.x, event.y, event.z);
                        event.setCanceled(true);
                    }
                }
            }
        }
    }

    /**
     * Make a complete copy of the argument.
     *
     * @param event to copy over
     * @return the copy
     */
    private static PlayerInteractEvent copy(PlayerInteractEvent event) {
        PlayerInteractEvent copy = new PlayerInteractEvent(
                event.entityPlayer,
                event.action,
                event.x,
                event.y,
                event.z,
                event.face,
                event.world);
        if (event.isCanceled()) {
            copy.setCanceled(true);
        }
        copy.useItem = event.useItem;
        copy.useBlock = event.useBlock;
        return copy;
    }

    /**
     * Attempts to right-click-use an item by the given EntityPlayer
     */
    public static boolean tryUseItem(EntityPlayer entityPlayer, ItemStack itemStack, Side side) {
        final int i = itemStack.stackSize;
        final int j = itemStack.getItemDamage();
        ItemStack itemstack1 = itemStack.useItemRightClick(entityPlayer.getEntityWorld(), entityPlayer);

        if (itemstack1 == itemStack && (itemstack1 == null || itemstack1.stackSize == i
                && (side.isServer() ? (itemstack1.getMaxItemUseDuration() <= 0 && itemstack1.getItemDamage() == j)
                        : true))) {
            return false;
        } else {
            BattlegearUtils.setPlayerCurrentItem(entityPlayer, itemstack1);
            if (side.isServer() && ((EntityPlayerMP) entityPlayer).theItemInWorldManager.isCreative()) {
                itemstack1.stackSize = i;
                if (itemstack1.isItemStackDamageable()) {
                    itemstack1.setItemDamage(j);
                }
            }
            if (itemstack1.stackSize <= 0) {
                entityPlayer.destroyCurrentEquippedItem();
            }
            if (side.isServer() && !entityPlayer.isUsingItem()) {
                ((EntityPlayerMP) entityPlayer).sendContainerToPlayer(entityPlayer.inventoryContainer);
            }
            return true;
        }
    }

    public static void sendOffSwingEvent(PlayerInteractEvent player, ItemStack mainHandItem, ItemStack offhandItem) {
        PlayerEventChild.OffhandSwingEvent event = new PlayerEventChild.OffhandSwingEvent(copy(player), offhandItem);
        if (event.mainHand != null && BattlegearUtils.usagePriorAttack(event.mainHand, event.getPlayer(), false)) {
            event.setCanceled(true);
        }
        if (!MinecraftForge.EVENT_BUS.post(event)) {
            ((IBattlePlayer) event.entityPlayer).battlegear2$swingOffItem();
        }
    }

    /**
     * Receive the swing event, send packet around for animation on other clients
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onOffhandSwingLast(PlayerEventChild.OffhandSwingEvent event) {
        Battlegear.proxy.sendAnimationPacket(EnumBGAnimations.OffHandSwing, event.entityPlayer);
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public void playerInteractEntity(EntityInteractEvent event) {
        if (isFake(event.entityPlayer)) return;
        if (((IBattlePlayer) event.entityPlayer).battlegear2$getSpecialActionTimer() > 0) {
            event.setCanceled(true);
            event.entityPlayer.isSwingInProgress = false;
        }
    }

    @SuppressWarnings("deprecation")
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onOffhandAttack(PlayerEventChild.OffhandAttackEvent event) {
        if (event.offHand != null) {
            if (event.offHand.getItem() instanceof IOffhandDual) {
                event.swingOffhand = ((IOffhandDual) event.offHand.getItem())
                        .offhandAttackEntity(event, event.mainHand, event.offHand);
            } else if (event.offHand.getItem() instanceof IOffhandListener) {
                ((IOffhandListener) event.offHand.getItem()).onAttackEntity(event, true);
            } else if (event.offHand.getItem() instanceof IShield
                    || BattlegearUtils.usagePriorAttack(event.offHand, event.getPlayer(), true)) {
                        event.swingOffhand = false;
                        event.shouldAttack = false;
                    } else
                if (event.offHand.getItem() instanceof IArrowContainer2) {
                    event.setCanceled(true);
                }
        }
        if (event.mainHand != null) {
            if (event.mainHand.getItem() instanceof IOffhandListener) {
                ((IOffhandListener) event.mainHand.getItem()).onAttackEntity(event, false);
            } else if (event.shouldAttack && !event.isCanceled()
                    && BattlegearUtils.usagePriorAttack(event.mainHand, event.getPlayer(), false)) {
                        event.cancelParent = false;
                    }
        }
    }

    @SuppressWarnings("deprecation")
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onOffhandUse(PlayerEventChild.UseOffhandItemEvent offhandItemEvent) {
        if (offhandItemEvent.offhand != null) {
            ItemStack offhandItem = offhandItemEvent.offhand;
            if (!BattlegearUtils.usagePriorAttack(offhandItem, offhandItemEvent.getPlayer(), true)) {
                offhandItemEvent.event.useItem = Event.Result.DENY;
                if (offhandItemEvent.onBlock()) {
                    offhandItemEvent.event.useBlock = Event.Result.DENY;
                }
            }
            if (offhandItem.getItem() instanceof IOffhandDual) {
                if (offhandItemEvent.onBlock()) {
                    offhandItemEvent.swingOffhand = ((IOffhandDual) offhandItem.getItem()).offhandClickBlock(
                            copy(offhandItemEvent.event),
                            offhandItemEvent.getPlayer().getCurrentEquippedItem(),
                            offhandItem);
                } else {
                    offhandItemEvent.swingOffhand = ((IOffhandDual) offhandItem.getItem()).offhandClickAir(
                            copy(offhandItemEvent.event),
                            offhandItemEvent.getPlayer().getCurrentEquippedItem(),
                            offhandItem);
                }
            } else if (offhandItem.getItem() instanceof IShield || offhandItem.getItem() instanceof IArrowContainer2
                    || BattlegearUtils.usagePriorAttack(offhandItem, offhandItemEvent.getPlayer(), true)) {
                        offhandItemEvent.swingOffhand = false;
                    }
            Event.Result cancel = offhandItemEvent.swingOffhand ? Event.Result.DEFAULT : Event.Result.ALLOW;
            if (offhandItem.getItem() instanceof IHandListener) {
                if (offhandItemEvent.onBlock()) {
                    cancel = ((IHandListener) offhandItem.getItem()).onClickBlock(
                            offhandItemEvent.event,
                            offhandItemEvent.getPlayer().getCurrentEquippedItem(),
                            offhandItem,
                            true);
                } else if (offhandItem.getItem() instanceof IOffhandListener) {
                    cancel = ((IOffhandListener) offhandItem.getItem()).onClickAir(
                            offhandItemEvent.getPlayer(),
                            offhandItemEvent.getPlayer().getCurrentEquippedItem(),
                            offhandItem);
                }
            }
            if (cancel == Event.Result.DENY) offhandItemEvent.setCanceled(true);
            else if (cancel == Event.Result.DEFAULT) offhandItemEvent.swingOffhand = true;
        }
        if (!offhandItemEvent.isCanceled() && offhandItemEvent.swingOffhand) {
            ItemStack mainHand = offhandItemEvent.getPlayer().getCurrentEquippedItem();
            if (mainHand != null && BattlegearUtils.usagePriorAttack(mainHand, offhandItemEvent.getPlayer(), false)) {
                offhandItemEvent.swingOffhand = false;
            }
        }
    }

    @SubscribeEvent
    public void shieldHook(LivingHurtEvent event) {
        if (isFake(event.entity)) return;
        if (event.entity instanceof IBattlePlayer) {
            EntityPlayer player = (EntityPlayer) event.entity;
            if (((IBattlePlayer) player).battlegear2$getSpecialActionTimer() > 0) {
                event.setCanceled(true);
            } else if (((IBattlePlayer) player).battlegear2$isBlockingWithShield()) {
                final ItemStack shield = BackhandUtils.getOffhandItem(player);
                final float dmg = event.ammount;
                if (((IShield) shield.getItem()).canBlock(shield, event.source)) {
                    boolean shouldBlock = true;
                    Entity opponent = event.source.getEntity();
                    if (opponent != null) {
                        float yaw = getAngle(opponent, player);
                        float blockAngle = ((IShield) shield.getItem()).getBlockAngle(shield);
                        shouldBlock = yaw < blockAngle && yaw > -blockAngle;
                    }

                    if (shouldBlock) {
                        PlayerEventChild.ShieldBlockEvent blockEvent = new PlayerEventChild.ShieldBlockEvent(
                                new PlayerEvent(player),
                                shield,
                                event.source,
                                dmg);
                        MinecraftForge.EVENT_BUS.post(blockEvent);
                        if (blockEvent.ammountRemaining > 0.0F) {
                            event.ammount = blockEvent.ammountRemaining;
                        } else {
                            event.setCanceled(true);
                        }

                        if (blockEvent.performAnimation) {
                            Battlegear.packetHandler.sendPacketAround(
                                    player,
                                    32,
                                    new BattlegearShieldFlashPacket(player, dmg).generatePacket());
                            ((IShield) shield.getItem()).blockAnimation(player, dmg);
                        }

                        if (event.source.isProjectile() && event.source.getSourceOfDamage() instanceof IProjectile) {
                            if (shield.getItem() instanceof IArrowCatcher) {
                                if (((IArrowCatcher) shield.getItem())
                                        .catchArrow(shield, player, (IProjectile) event.source.getSourceOfDamage())) {
                                    // TODO-Backhand-Compat : Is this needed?
                                    // ((IInventoryPlayerBattle) player.inventory).battlegear2$setDirty(true);
                                }
                            }
                        }

                        if (blockEvent.damageShield && !player.capabilities.isCreativeMode) {
                            float red = ((IShield) shield.getItem()).getDamageReduction(shield, event.source);
                            if (red < dmg) {
                                int oldSlot = player.inventory.currentItem;
                                player.inventory.currentItem = ((IOffhandInventory) player.inventory)
                                        .backhand$getOffhandSlot();
                                shield.damageItem(Math.round(dmg - red), player);
                                if (shield.stackSize <= 0) {
                                    player.destroyCurrentEquippedItem();
                                }
                                player.inventory.currentItem = oldSlot;
                            }
                        }
                    }
                }
            }
        }
    }

    private float getAngle(Entity opponent, Entity player) {
        double d0 = opponent.posX - player.posX;
        double d1;

        for (d1 = opponent.posZ - player.posZ; d0 * d0 + d1 * d1
                < 1.0E-4D; d1 = (Math.random() - Math.random()) * 0.01D) {
            d0 = (Math.random() - Math.random()) * 0.01D;
        }

        float yaw = (float) (Math.atan2(d1, d0) * 180.0D / Math.PI) - player.rotationYaw;
        yaw = yaw - 90;

        while (yaw < -180) {
            yaw += 360;
        }
        while (yaw >= 180) {
            yaw -= 360;
        }
        return yaw;
    }

    /**
     * Apply the "bow loot" enchantment, on drops from mobs dying of projectile based damage Search first the right hand
     * of the archer, then the left hand (if archer is a player in battlemode)
     */
    @SubscribeEvent
    public void onDrop(LivingDropsEvent event) {
        if (event instanceof PlayerDropsEvent || !BaseEnchantment.bowLoot.isPresent()
                || event.drops.isEmpty()
                || !event.source.isProjectile()) {
            return;
        }
        final Entity killer = event.source.getEntity();
        if (!(killer instanceof EntityLivingBase)) {
            return;
        }
        int lvl = getBowLootEnchLevel(((EntityLivingBase) killer).getHeldItem());
        if (lvl <= 0 && event.recentlyHit && killer instanceof IBattlePlayer && !isFake(killer)) {
            lvl = getBowLootEnchLevel(BackhandUtils.getOffhandItem((EntityPlayer) killer));
        }
        if (lvl > 0) {
            addLootFromEnchant(lvl, event.drops);
        }
    }

    private static int getBowLootEnchLevel(ItemStack stack) {
        return EnchantmentHelper.getEnchantmentLevel(BaseEnchantment.bowLoot, stack);
    }

    /**
     * The "bow loot" enchantment effect: Multiplies each drop's stack size by the enchantment level + 1 (level capped
     * at 63), splitting into extra stacks past the max stack size
     *
     * @param lvl   the "bow loot" enchantment level
     * @param drops to add drops to
     */
    private static void addLootFromEnchant(int lvl, List<EntityItem> drops) {
        final int maxLevel = 63;
        final int multiplier = Math.min(lvl, maxLevel) + 1;
        List<EntityItem> extraDrops = null;
        for (final EntityItem item : drops) {
            final ItemStack drop = item.getEntityItem();
            if (drop == null || !drop.isStackable()) {
                continue;
            }
            final int maxStackSize = drop.getMaxStackSize();
            int remaining = drop.stackSize * multiplier;
            drop.stackSize = Math.min(remaining, maxStackSize);
            remaining -= drop.stackSize;
            while (remaining > 0) {
                final ItemStack extraDrop = drop.copy();
                extraDrop.stackSize = Math.min(remaining, maxStackSize);
                remaining -= extraDrop.stackSize;
                final EntityItem extraItem = new EntityItem(item.worldObj, item.posX, item.posY, item.posZ, extraDrop);
                extraItem.motionX = item.motionX;
                extraItem.motionY = item.motionY;
                extraItem.motionZ = item.motionZ;
                extraItem.delayBeforeCanPickup = item.delayBeforeCanPickup;
                if (extraDrops == null) {
                    extraDrops = new ArrayList<>();
                }
                extraDrops.add(extraItem);
            }
        }
        if (extraDrops != null) {
            drops.addAll(extraDrops);
        }
    }
}
