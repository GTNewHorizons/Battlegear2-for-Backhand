package mods.battlegear2.packet;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;

import io.netty.buffer.ByteBuf;
import mods.battlegear2.api.heraldry.IHeraldryItem;
import mods.battlegear2.client.utils.ImageData;

public final class BattlegearChangeHeraldryPacket extends AbstractMBPacket {

    public static final String packetName = "MB2|Heraldry";
    /** Two bytes per pixel, see {@link ImageData#getByteArray()} */
    private static final int DATA_SIZE = ImageData.IMAGE_RES * ImageData.IMAGE_RES * 2;
    private byte[] data;

    public BattlegearChangeHeraldryPacket() {}

    public BattlegearChangeHeraldryPacket(byte[] dat) {
        data = dat;
    }

    @Override
    public String getChannel() {
        return packetName;
    }

    @Override
    public void write(ByteBuf out) {
        out.writeInt(data.length);
        out.writeBytes(data);
    }

    @Override
    public void process(ByteBuf in, EntityPlayer player) {
        if (in.readableBytes() < 4 + DATA_SIZE || in.readInt() != DATA_SIZE) {
            return;
        }
        data = new byte[DATA_SIZE];
        in.readBytes(data);
        if (player != null) {
            ItemStack targetEquip = player.getCurrentEquippedItem();
            if (targetEquip != null && targetEquip.getItem() instanceof IHeraldryItem) {
                ((IHeraldryItem) targetEquip.getItem()).setHeraldry(targetEquip, data);
            }
        }
    }
}
