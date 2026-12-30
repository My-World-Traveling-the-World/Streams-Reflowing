package dev.streamsreflowing.compat.streamscontrol.client;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.streamsreflowing.compat.streamscontrol.client.StreamsConfigDraft.Field;
import dev.streamsreflowing.compat.streamscontrol.client.StreamsConfigDraft.Group;
import java.util.Locale;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;

final class StreamsMenuWidgets {
    static final int ACCENT = 0xff71e0eb;
    static final int DEEP = 0xff16788a;
    static final int TEXT = 0xfff2f4f2;
    static final int SOFT = 0xffa6b9c5;
    static final int RULE = 0xff32434e;
    static final int INPUT = 0xff101921;
    static final int ERROR = 0xffffb190;
    static final int RESET = 18;
    static final int CHECK = 19;
    private static final ResourceLocation ICONS = ResourceLocation.fromNamespaceAndPath(
            "streamsreflowing", "textures/gui/config_icons.png");

    private StreamsMenuWidgets() {}

    static MutableComponent tr(String key, Object... args) {
        return Component.translatable("streamsreflowing.configuration." + key, args);
    }

    static Component label(Group group) {
        return tr("group." + group.name().toLowerCase(Locale.ROOT));
    }

    static Component pretty(Field field, String value) {
        return switch (field.kind) {
            case FLAG -> Component.translatable(Boolean.parseBoolean(value) ? "options.on" : "options.off");
            case CHOICE -> tr(field.key + ".choice." + value);
            case LIST -> value.isBlank() ? tr("empty") : Component.literal(value);
            default -> Component.literal(value).append(" ").append(unit(field));
        };
    }

    static Component unit(Field field) {
        return field.unit.isEmpty() ? Component.empty() : tr("unit." + field.unit);
    }

    static void icon(GuiGraphics graphics, int index, int x, int y, int size, int color) {
        RenderSystem.enableBlend();
        graphics.setColor((color >> 16 & 255) / 255f, (color >> 8 & 255) / 255f, (color & 255) / 255f, 1);
        graphics.blit(ICONS, x, y, size, size, (index % 16) * 20f, (index / 16) * 20f, 20, 20, 320, 40);
        graphics.setColor(1, 1, 1, 1);
        RenderSystem.disableBlend();
    }

    static void box(GuiGraphics graphics, int x, int y, int width, int height, int fill, int edge) {
        graphics.fill(x, y, x + width, y + height, fill);
        graphics.renderOutline(x, y, width, height, edge);
    }

    static String fit(Font font, Component text, int width) {
        if (font.width(text) <= width) return text.getString();
        return font.plainSubstrByWidth(text.getString(), Math.max(0, width - font.width("…"))) + "…";
    }

    static Action button(Font font, int x, int y, int width, int height, Component text, boolean primary,
                         int icon, Runnable action) {
        return new Action(x, y, width, height, text, action, (graphics, button) -> {
            boolean over = button.highlighted();
            int fill = primary ? ACCENT : 0xff2c3a45;
            int color = primary ? 0xff09212a : TEXT;
            if (!button.active) {
                fill = 0xff1a2630;
                color = 0xff728592;
            }
            box(graphics, x, y, width, height, fill, over ? TEXT : primary && button.active ? ACCENT : 0xff50616e);
            graphics.fill(x + 1, y + 1, x + width - 1, y + 2, over ? 0x66ffffff : 0x27ffffff);
            graphics.fill(x + 1, y + height - 3, x + width - 1, y + height - 1, 0x25000000);
            int gap = icon >= 0 && font.width(text) + 19 <= width ? 13 : 0;
            String caption = fit(font, text, width - 6 - gap);
            int left = x + (width - font.width(caption) - gap) / 2;
            int top = y + (height - font.lineHeight) / 2;
            if (gap > 0) icon(graphics, icon, left, top - 1, 10, color);
            graphics.drawString(font, caption, left + gap, top, color, false);
        });
    }

    @FunctionalInterface
    interface Painter {
        void draw(GuiGraphics graphics, Action button);
    }

    static final class Action extends Button {
        private final Painter painter;

        Action(int x, int y, int width, int height, Component text, Runnable action, Painter painter) {
            super(x, y, width, height, text, button -> action.run(), DEFAULT_NARRATION);
            this.painter = painter;
        }

        boolean highlighted() {
            return active && isHoveredOrFocused();
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            painter.draw(graphics, this);
        }
    }

    /** Preserve the full click target while centring the text in our borderless fields. */
    static final class Input extends EditBox {
        private final Font font;
        boolean centered;

        Input(Font font, int x, int y, int width, int height, Component name, String value) {
            super(font, x, y, width, height, name);
            this.font = font;
            setBordered(false);
            setMaxLength(128);
            setValue(value);
        }

        private int offset() {
            return centered && !isFocused() ? Math.max(0, (getWidth() - font.width(getValue())) / 2) : 0;
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            super.onClick(Math.max(getX(), mouseX - offset()), mouseY);
        }

        @Override
        public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            graphics.pose().pushPose();
            graphics.pose().translate(offset(), (getHeight() - 8) / 2, 0);
            super.renderWidget(graphics, mouseX, mouseY, partialTick);
            graphics.pose().popPose();
        }
    }
}
