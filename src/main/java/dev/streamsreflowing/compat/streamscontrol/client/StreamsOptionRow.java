package dev.streamsreflowing.compat.streamscontrol.client;

import dev.streamsreflowing.compat.streamscontrol.client.StreamsConfigDraft.Field;
import dev.streamsreflowing.compat.streamscontrol.client.StreamsConfigDraft.Kind;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;

import static dev.streamsreflowing.compat.streamscontrol.client.StreamsMenuWidgets.*;

final class StreamsOptionRow {
    private static final int CONTROL_HEIGHT = 18;
    private static final int STEP_WIDTH = 15;
    final Field field;
    final int offset, height;
    final List<AbstractWidget> controls = new ArrayList<>();
    private final Font font;
    private final int left, right, controlX, controlWidth;
    private final List<FormattedCharSequence> description;
    private final Component name;
    private final boolean stacked;
    private final Action reset;
    private Input number;
    private int top;

    StreamsOptionRow(Field field, Font font, int left, int right, int offset, int minHeight,
                     boolean searching, Runnable openDialog) {
        this.field = field;
        this.font = font;
        this.left = left;
        this.right = right;
        this.offset = offset;
        name = tr(field.key);
        stacked = right - left < 342;
        controlWidth = field.kind == Kind.FLAG ? 29 : Math.clamp((right - left) / 4, 98, 120);
        controlX = right - controlWidth - 22;
        Component help = tr(field.key + ".help");
        if (searching) help = label(field.group).copy().append(" · ").append(help);
        description = font.split(help, (stacked ? right : controlX - 9) - left);
        height = Math.max(minHeight, (stacked ? 30 : 23) + 10 * description.size());
        switch (field.kind) {
            case FLAG -> controls.add(new Action(controlX, 0, controlWidth, CONTROL_HEIGHT, name,
                    () -> field.set(Boolean.toString(!Boolean.parseBoolean(field.input()))), this::drawSwitch));
            case CHOICE, LIST -> controls.add(new Action(controlX, 0, controlWidth, CONTROL_HEIGHT, name,
                    openDialog, this::drawChoice));
            default -> buildNumber();
        }
        reset = new Action(right - 17, 0, 17, CONTROL_HEIGHT, tr("resetOne", name), this::reset,
                (graphics, button) -> icon(graphics, RESET, button.getX() + 3, button.getY() + 3, 11,
                        !button.active ? 0xff51636f : button.highlighted() || field.changed() ? ACCENT : SOFT));
        reset.setTooltip(Tooltip.create(tr("default", pretty(field, field.defaultValue))));
        controls.add(reset);
    }

    private void buildNumber() {
        int unitWidth = font.width(unit(field));
        int space = controlWidth - 2 * STEP_WIDTH - 8;
        if (unitWidth > 0 && space - unitWidth >= 32) space -= unitWidth + 3;
        number = new Input(font, controlX + STEP_WIDTH + 4, 0, space, CONTROL_HEIGHT, name, field.input());
        number.centered = true;
        number.setResponder(field::set);
        controls.add(stepButton(-1, controlX));
        controls.add(number);
        controls.add(stepButton(1, controlX + controlWidth - STEP_WIDTH));
    }

    private Action stepButton(int direction, int x) {
        Component message = tr(direction < 0 ? "less" : "more", name);
        return new Action(x, 0, STEP_WIDTH, CONTROL_HEIGHT, message, () -> step(direction), (graphics, button) -> {
            int y = button.getY();
            box(graphics, x, y, STEP_WIDTH, CONTROL_HEIGHT, button.highlighted() ? DEEP : 0xff2d3d48, RULE);
            int cx = x + STEP_WIDTH / 2;
            int cy = y + CONTROL_HEIGHT / 2;
            graphics.fill(cx - 3, cy, cx + 4, cy + 1, TEXT);
            if (direction > 0) graphics.fill(cx, cy - 3, cx + 1, cy + 4, TEXT);
        });
    }

    void step(int direction) {
        number.setValue(field.step(direction));
    }

    void reset() {
        field.reset();
        if (number != null) number.setValue(field.input());
    }

    Input number() {
        return number;
    }

    void move(int listTop, int listBottom, int scroll) {
        top = listTop + offset - scroll;
        int controlY = top + (stacked ? 4 : (height - CONTROL_HEIGHT) / 2);
        for (AbstractWidget widget : controls) {
            widget.setY(controlY);
            widget.visible = controlY < listBottom && controlY + CONTROL_HEIGHT > listTop;
        }
    }

    boolean overDescription(double x, double y) {
        return x >= left && x < (stacked && y > top + 22 ? right : controlX - 4)
                && y >= top && y < top + height;
    }

    void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int center = top + height / 2;
        boolean hovered = mouseY >= top && mouseY < top + height && mouseX >= left && mouseX < right;
        if (hovered) graphics.fill(left - 3, top, right + 3, top + height, 0x06ffffff);
        graphics.fill(left, top + height - 1, right, top + height, RULE);
        int titleY = stacked ? top + 9 : center - (12 + description.size() * 10) / 2;
        String title = fit(font, name, controlX - left - 12);
        graphics.drawString(font, title, left, titleY, overDescription(mouseX, mouseY) ? ACCENT : TEXT, false);
        if (field.changed()) {
            int x = left + font.width(title) + 4;
            graphics.fill(x, titleY + 2, x + 3, titleY + 5, field.invalid() ? ERROR : ACCENT);
        }
        int textY = stacked ? top + 24 : titleY + 12;
        if (field.invalid()) {
            graphics.drawString(font, fit(font, error(), (stacked ? right : controlX - 5) - left),
                    left, textY, ERROR, false);
        } else {
            for (var line : description) {
                graphics.drawString(font, line, left, textY, SOFT, false);
                textY += 10;
            }
        }
        reset.active = !field.atDefault();
        if (number != null) {
            box(graphics, controlX, number.getY(), controlWidth, CONTROL_HEIGHT, INPUT,
                    field.invalid() ? ERROR : number.isFocused() ? ACCENT : 0xff3b4c58);
            number.setTextColor(field.invalid() ? ERROR : ACCENT);
            if (!field.unit.isEmpty() && number.getRight() + 4 < controlX + controlWidth - STEP_WIDTH) {
                graphics.drawString(font, unit(field), number.getRight() + 3, number.getY() + 5, SOFT, false);
            }
        }
        for (AbstractWidget widget : controls) {
            widget.render(graphics, mouseX, mouseY, partialTick);
        }
    }

    private void drawSwitch(GuiGraphics graphics, Action button) {
        boolean enabled = Boolean.parseBoolean(field.input());
        int y = button.getY() + 1;
        box(graphics, controlX, y, controlWidth, 15, enabled ? DEEP : 0xff394955,
                button.highlighted() ? TEXT : enabled ? 0xff54a9b3 : 0xff65727d);
        int thumb = controlX + (enabled ? 16 : 2);
        graphics.fill(thumb, y + 2, thumb + 11, y + 13, enabled ? ACCENT : 0xffb9c4cb);
        graphics.fill(thumb, y + 2, thumb + 11, y + 3, 0x99ffffff);
        graphics.fill(thumb, y + 11, thumb + 11, y + 13, 0x33000000);
        if (enabled) icon(graphics, CHECK, controlX + 3, y + 3, 10, TEXT);
        else graphics.fill(controlX + 17, y + 7, controlX + 24, y + 8, SOFT);
    }

    private void drawChoice(GuiGraphics graphics, Action button) {
        boolean list = field.kind == Kind.LIST;
        int y = button.getY();
        box(graphics, controlX, y, controlWidth, CONTROL_HEIGHT, list ? INPUT : 0xff273845,
                button.highlighted() ? ACCENT : 0xff455865);
        String value = field.input();
        Component caption = list ? tr("edit", value.isEmpty() ? 0 : value.split(",").length) : pretty(field, value);
        graphics.drawString(font, fit(font, caption, controlWidth - (list ? 10 : 21)),
                controlX + 6, y + 5, list ? ACCENT : TEXT, false);
        if (!list) icon(graphics, 23, button.getRight() - 14, y + 4, 10, SOFT);
    }

    Component tooltip(String effective) {
        MutableComponent tip = name.copy().withColor(ACCENT).append("\n")
                .append(tr(field.key + ".help").withColor(TEXT)).append("\n")
                .append(tr("default", pretty(field, field.defaultValue)).withColor(SOFT));
        if (field.key.equals("enabled") || field.key.equals("runtimeEnabled")) {
            tip.append("\n").append(tr("prewarmSwitch").withColor(SOFT));
        }
        if (number != null) tip.append("\n").append(range().withColor(field.invalid() ? ERROR : SOFT));
        if (!effective.isEmpty()) tip.append("\n").append(tr("effective", pretty(field, effective)));
        tip.append("\n").append(Component.literal(field.key).withColor(SOFT));
        return tip;
    }

    private Component error() {
        if (field.kind == Kind.PLATE) return range();
        return tr(field.kind == Kind.DECIMAL ? "numberError" : "integerError", range());
    }

    private MutableComponent range() {
        if (field.kind == Kind.PLATE) return tr("plateRange");
        if (field.key.equals("connectRadius")) return tr("connectRange");
        if (field.max == Integer.MAX_VALUE || field.max == Double.MAX_VALUE) {
            return tr("minimum", format(field.min));
        }
        return tr("range", format(field.min), format(field.max));
    }

    private static String format(double number) {
        return number == (int) number ? Integer.toString((int) number) : Double.toString(number);
    }
}
