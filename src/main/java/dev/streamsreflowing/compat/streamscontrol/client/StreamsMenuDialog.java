package dev.streamsreflowing.compat.streamscontrol.client;

import dev.streamsreflowing.compat.streamscontrol.client.StreamsConfigDraft.Field;
import dev.streamsreflowing.compat.streamscontrol.client.StreamsConfigDraft.Kind;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import static dev.streamsreflowing.compat.streamscontrol.client.StreamsMenuWidgets.*;

/** Selections and list edits return to the same draft, with its search and scroll position intact. */
final class StreamsMenuDialog extends Screen {
    private final StreamsUnifiedConfigScreen parent;
    private final Field field;
    private final Component message;
    private final Component accept;
    private final Runnable confirmed;
    private List<FormattedCharSequence> lines;
    private int left, top, panelWidth, panelHeight;
    private String entries;
    private String badEntry = "";
    private MultiLineEditBox editor;
    private Action apply;

    StreamsMenuDialog(StreamsUnifiedConfigScreen parent, Field field) {
        super(tr(field.key));
        this.parent = parent;
        this.field = field;
        message = tr(field.key + ".help");
        accept = Component.translatable("gui.done");
        entries = field.input().replace(',', '\n');
        confirmed = () -> field.set(field.normalizeList(entries));
    }

    StreamsMenuDialog(StreamsUnifiedConfigScreen parent, Component title, Component message, Component accept,
                      Runnable confirmed) {
        super(title);
        this.parent = parent;
        field = null;
        this.message = message;
        this.accept = accept;
        this.confirmed = confirmed;
    }

    @Override
    protected void init() {
        boolean list = field != null && field.kind == Kind.LIST;
        boolean choice = field != null && field.kind == Kind.CHOICE;
        panelWidth = Math.min(width - 20, choice ? 248 : 304);
        left = (width - panelWidth) / 2;
        Component body = list ? message.copy().append("\n").append(tr("listHint")) : message;
        lines = font.split(body, panelWidth - 28);
        int headingHeight = 32 + lines.size() * 11;
        int availableHeight = height - headingHeight - 52;
        int rowHeight = choice ? Math.clamp(availableHeight / field.choices.size(), 14, 21) : 0;
        int content = choice ? field.choices.size() * rowHeight : list ? Math.min(124, availableHeight) : 4;
        panelHeight = headingHeight + content + 39;
        top = (height - panelHeight) / 2;
        int y = top + headingHeight;
        if (choice) {
            for (String value : field.choices) {
                boolean selected = value.equals(field.input());
                addRenderableWidget(button(font, left + 12, y, panelWidth - 24, rowHeight - 2,
                        pretty(field, value), selected, selected ? CHECK : -1, () -> {
                            field.set(value);
                            onClose();
                        }));
                y += rowHeight;
            }
        }
        if (list) {
            editor = addRenderableWidget(new MultiLineEditBox(font, left + 12, y, panelWidth - 30,
                    content - 12, tr("empty"), title));
            editor.setValue(entries);
            editor.setValueListener(this::validate);
        }
        int right = left + panelWidth - 12;
        int buttonY = top + panelHeight - 29;
        addRenderableWidget(button(font, right - (choice ? 73 : 151), buttonY, 73, 19,
                Component.translatable("gui.back"), false, -1, this::onClose));
        if (!choice) {
            apply = addRenderableWidget(button(font, right - 73, buttonY, 73, 19, accept, true, -1, () -> {
                confirmed.run();
                if (minecraft.screen == this) onClose();
            }));
            if (list) validate(entries);
        }
    }

    private void validate(String text) {
        entries = text;
        badEntry = field.invalidEntry(text);
        apply.active = badEntry.isEmpty();
    }

    @Override
    protected void setInitialFocus() {
        if (editor != null) setInitialFocus(editor);
        else super.setInitialFocus();
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        parent.render(graphics, -1, -1, partialTick);
        graphics.fill(0, 0, width, height, 0xbf03080f);
        box(graphics, left, top, panelWidth, panelHeight, 0xff192630, 0xff637580);
        graphics.drawString(font, title, left + 12, top + 10, ACCENT, false);
        int y = top + 25;
        for (var line : lines) {
            graphics.drawString(font, line, left + 12, y, SOFT, false);
            y += 11;
        }
        if (!badEntry.isEmpty()) {
            graphics.drawString(font, fit(font, tr("badList", badEntry), panelWidth - 24),
                    left + 12, top + panelHeight - 47, ERROR, false);
        }
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }
}
