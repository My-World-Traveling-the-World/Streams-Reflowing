package dev.streamsreflowing.compat.streamscontrol.client;

import com.mojang.math.Axis;
import dev.streamsreflowing.Constants;
import dev.streamsreflowing.compat.streamscontrol.client.StreamsConfigDraft.Field;
import dev.streamsreflowing.compat.streamscontrol.client.StreamsConfigDraft.Group;
import dev.streamsreflowing.fabric.StreamsConfigFiles;
import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.glfw.GLFW;

import static dev.streamsreflowing.compat.streamscontrol.client.StreamsMenuWidgets.*;

/** The shared Mod Menu and create-world editor. Only Save publishes changes. */
public final class StreamsUnifiedConfigScreen extends Screen {
    private static final ResourceLocation BANNER = ResourceLocation.fromNamespaceAndPath(
            "streamsreflowing", "textures/gui/config_banner.png");
    private static final Group[] GROUPS = Group.values();
    private final Screen parent;
    private final StreamsConfigDraft draft;
    private final List<Field> all;
    private final Map<Group, List<Field>> groups = new EnumMap<>(Group.class);
    private final Map<Group, Action> tabs = new EnumMap<>(Group.class);
    private final List<StreamsOptionRow> rows = new ArrayList<>();
    private Group group = Group.QUICK;
    private String query = "";
    private boolean loadFailed, saveFailed;
    private int left, top, right, bottom, bannerBottom, footerTop, pad;
    private int contentX, listTop, listRight, listHeight, contentHeight, scroll;
    private boolean horizontal, dragging;
    private int dragOffset;
    private Input search;
    private Input invalidInput;
    private Action clearSearch, resetPage;
    private StreamsOptionRow hovered;
    private long hoverTime;

    public StreamsUnifiedConfigScreen(Screen parent) {
        super(Component.translatable("plaincraft.streams.title"));
        this.parent = parent;
        Map<String, String> saved = Map.of();
        try {
            saved = StreamsConfigFiles.read(FabricLoader.getInstance().getConfigDir());
        } catch (IOException | IllegalArgumentException failure) {
            loadFailed = true;
            Constants.LOG.warn("Could not read Streams settings", failure);
        }
        draft = new StreamsConfigDraft(saved);
        all = draft.all();
        for (Group category : GROUPS) groups.put(category, draft.group(category));
    }

    @Override
    protected void init() {
        int frameWidth = Math.min(width - 4, 820);
        int frameHeight = Math.min(height - 4, 500);
        left = (width - frameWidth) / 2;
        top = (height - frameHeight) / 2;
        right = left + frameWidth;
        bottom = top + frameHeight;
        horizontal = width <= 400 || frameHeight < 206;
        pad = Math.clamp(frameWidth / 40, 8, 17);
        bannerBottom = top + Math.clamp(frameHeight * 18 / 100, 29, 90);
        footerTop = bottom - (frameHeight < 300 ? 30 : 36);
        contentX = left + pad + (horizontal ? 0 : Math.clamp(frameWidth / 4, 100, 158));
        listTop = headerTop() + (frameHeight < 300 ? 26 : 32);
        listHeight = footerTop - listTop;
        listRight = right - pad - 2;
        dragging = false;
        invalidInput = null;
        rows.clear();
        addCategories();
        addSearch();
        addFooter();
        updateRows();
    }

    private int headerTop() {
        return bannerBottom + (horizontal ? 23 : 0);
    }

    private void addCategories() {
        tabs.clear();
        int railWidth = contentX - pad - left;
        int spacing = Math.clamp((footerTop - bannerBottom - 17) / GROUPS.length, 15, 31);
        for (Group category : GROUPS) {
            int index = category.ordinal();
            int y = bannerBottom + 6 + index * spacing + (index == 0 ? 0 : 6);
            Action tab = new Action(left + 5, y, railWidth - 10, spacing - 1, label(category),
                    () -> choose(category), (graphics, button) -> drawTab(graphics, button, category));
            tabs.put(category, addRenderableWidget(tab));
        }
        if (horizontal) {
            addRenderableWidget(button(font, left + 2, bannerBottom + 2, 16, 19,
                    Component.literal("<"), false, -1, () -> nextGroup(-1)));
            addRenderableWidget(button(font, right - 18, bannerBottom + 2, 16, 19,
                    Component.literal(">"), false, -1, () -> nextGroup(1)));
            positionTabs();
        }
    }

    private void positionTabs() {
        if (!horizontal) return;
        int first = Math.clamp(group.ordinal() - 1, 0, GROUPS.length - 3);
        int tabWidth = (right - left - 40) / 3;
        tabs.forEach((category, tab) -> {
            int index = category.ordinal() - first;
            tab.visible = index >= 0 && index < 3;
            tab.setRectangle(tabWidth - 1, 19, left + 20 + tabWidth * index, bannerBottom + 2);
        });
    }

    private void drawTab(GuiGraphics graphics, Action tab, Group category) {
        int x = tab.getX(), y = tab.getY(), w = tab.getWidth(), h = tab.getHeight();
        int center = y + h / 2;
        boolean selected = category == group && query.isBlank();
        if (selected) {
            box(graphics, x, y, w, h, 0xff174353, 0xff285460);
            if (horizontal) graphics.fill(x, y + h - 2, x + w, y + h, ACCENT);
            else graphics.fill(x, y, x + 2, y + h, ACCENT);
        } else if (tab.highlighted()) {
            graphics.fill(x, y, x + w, y + h, 0xff1d323e);
        }
        int color = selected ? ACCENT : tab.highlighted() ? TEXT : 0xffbac9d2;
        List<Field> members = groups.get(category);
        int inset = w < 112 ? 4 : 8;
        icon(graphics, category.icon, x + inset, center - 5, 10, color);
        int textX = x + inset + 14;
        String count = Integer.toString(members.size());
        int countX = x + w - inset - font.width(count);
        String name = fit(font, tab.getMessage(), countX - textX - 6);
        graphics.drawString(font, name, textX, center - 4, color, false);
        graphics.drawString(font, count, countX, center - 4, selected ? ACCENT : SOFT, false);
        if (members.stream().anyMatch(Field::changed)) {
            int dot = textX + font.width(name) + 2;
            graphics.fill(dot, center - 2, dot + 3, center + 1, ACCENT);
        }
    }

    private void addSearch() {
        int y = headerTop() + (listTop - headerTop() - 18) / 2;
        int searchWidth = Math.clamp((right - left) / 4, 106, 152);
        search = addRenderableWidget(new Input(font, listRight - searchWidth + 17, y,
                searchWidth - 34, 18, tr("search"), query));
        search.setHint(tr("search").withColor(SOFT));
        search.setResponder(text -> {
            if (query.equals(text)) return;
            query = text;
            scroll = 0;
            updateRows();
        });
        clearSearch = addRenderableWidget(new Action(listRight - 16, y, 16, 18, tr("clear"),
                () -> search.setValue(""), (graphics, button) ->
                icon(graphics, 28, button.getX() + 3, button.getY() + 4, 10, button.highlighted() ? ACCENT : SOFT)));
    }

    private void addFooter() {
        int buttonHeight = bottom - footerTop < 33 ? 18 : 20;
        int y = footerTop + (bottom - footerTop - buttonHeight) / 2;
        resetPage = addRenderableWidget(new Action(left + pad, y, 87, buttonHeight, tr("resetPage"),
                this::confirmReset, (graphics, button) -> {
                    int color = !button.active ? 0xff596f7c : button.highlighted() ? ACCENT : SOFT;
                    icon(graphics, RESET, button.getX(), button.getY() + (buttonHeight - 10) / 2, 10, color);
                    graphics.drawString(font, button.getMessage(), button.getX() + 14,
                            button.getY() + (buttonHeight - 8) / 2, color, false);
                }));
        int applyWidth = horizontal ? 56 : 76;
        int cancelWidth = horizontal ? 45 : 57;
        int x = right - pad - applyWidth;
        addRenderableWidget(button(font, x - cancelWidth - 6, y, cancelWidth, buttonHeight,
                Component.translatable("gui.cancel"), false, -1, this::onClose));
        addRenderableWidget(button(font, x, y, applyWidth, buttonHeight, tr("save"), true,
                CHECK, this::save)).active = !loadFailed;
        resetPage.setWidth(Math.min(96, (right - left) / 3));
    }

    private void choose(Group category) {
        group = category;
        scroll = 0;
        if (query.isEmpty()) updateRows();
        else search.setValue("");
        positionTabs();
    }

    private void nextGroup(int direction) {
        choose(GROUPS[Math.floorMod(group.ordinal() + direction, GROUPS.length)]);
    }

    private void updateRows() {
        hovered = null;
        for (var row : rows) row.controls.forEach(this::removeWidget);
        rows.clear();
        contentHeight = 0;
        String needle = query.strip().toLowerCase(Locale.ROOT);
        boolean searching = !needle.isEmpty();
        clearSearch.visible = !query.isEmpty();
        resetPage.setMessage(tr(searching ? "resetResults" : "resetPage"));
        int minHeight = Math.clamp((bottom - top) / 10, 35, 47);
        for (Field field : searching ? all : groups.get(group)) {
            if (searching && !matches(field, needle)) continue;
            var row = new StreamsOptionRow(field, font, contentX, listRight, contentHeight, minHeight, searching,
                    () -> minecraft.setScreen(new StreamsMenuDialog(this, field)));
            row.controls.forEach(this::addWidget);
            rows.add(row);
            contentHeight += row.height;
        }
        scrollTo(scroll);
    }

    private boolean matches(Field field, String needle) {
        String source = field.key + " " + tr(field.key).getString() + " " + tr(field.key + ".help").getString()
                + " " + label(field.group).getString();
        return source.toLowerCase(Locale.ROOT).contains(needle);
    }

    private void scrollTo(int position) {
        scroll = Math.clamp(position, 0, maxScroll());
        hovered = null;
        for (var row : rows) row.move(listTop, footerTop, scroll);
        if (getFocused() instanceof AbstractWidget widget && !widget.visible) clearFocus();
    }

    private int maxScroll() {
        return Math.max(0, contentHeight - listHeight);
    }

    private int thumbHeight() {
        return Math.max(12, listHeight * listHeight / contentHeight);
    }

    private int thumbTop() {
        return listTop + (listHeight - thumbHeight()) * scroll / maxScroll();
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xff09131c);
        graphics.fillGradient(left, top, right, bottom, 0xff1c303a, 0xff17212a);
        graphics.renderOutline(left - 1, top - 1, right - left + 2, bottom - top + 2, 0xff485967);
        drawBanner(graphics);
        if (horizontal) {
            graphics.fill(left, bannerBottom, right, headerTop(), 0xff0d1921);
        } else {
            int split = contentX - pad;
            graphics.fillGradient(left, bannerBottom, split, footerTop, 0xff122631, 0xff0e171f);
            graphics.fill(split - 1, bannerBottom, split, footerTop, 0xff040b11);
            int divider = tabs.get(Group.QUICK).getBottom() + 3;
            graphics.fill(left + 11, divider, split - 11, divider + 1, RULE);
        }
        int y = search.getY();
        Component heading = query.isBlank() ? label(group) : tr("results");
        graphics.drawString(font, heading.copy().withStyle(style -> style.withBold(true)), contentX, y + 5, TEXT, false);
        Component total = tr("count", rows.size());
        int countX = contentX + font.width(heading) + 16;
        if (countX + font.width(total) < search.getX() - 21) {
            graphics.drawString(font, total, countX, y + 5, SOFT, false);
        }
        int x = search.getX() - 17;
        box(graphics, x, y, listRight - x, 18, INPUT, search.isFocused() ? ACCENT : 0xff3b4c58);
        icon(graphics, 20, x + 4, y + 4, 10, SOFT);
        if (query.isEmpty()) graphics.drawString(font, "/", listRight - 11, y + 5, SOFT, false);
        graphics.fill(contentX, listTop - 1, listRight, listTop, RULE);
        drawFooter(graphics);
    }

    private void drawBanner(GuiGraphics graphics) {
        int w = right - left;
        int h = bannerBottom - top;
        double scale = Math.max(w / 560.0, h / 104.0);
        int sourceW = (int) Math.round(w / scale);
        int sourceH = (int) Math.round(h / scale);
        graphics.blit(BANNER, left, top, w, h, 560 - sourceW, (104 - sourceH) / 2f, sourceW, sourceH, 560, 104);
        graphics.pose().pushPose();
        graphics.pose().translate(left, bannerBottom, 0);
        graphics.pose().mulPose(Axis.ZP.rotationDegrees(-90));
        graphics.fillGradient(0, 0, h, w * 3 / 5, 0xf807131d, 0x000b1629);
        graphics.pose().popPose();
        graphics.fill(left, bannerBottom - 1, right, bannerBottom, 0xff09141c);
        graphics.fill(left + 3, top + 3, left + 11, top + 4, 0x99ffffff);
        graphics.fill(left + 3, top + 3, left + 4, top + 11, 0x99ffffff);
        graphics.fill(right - 11, top + 3, right - 3, top + 4, 0x99ffffff);
        graphics.fill(right - 4, top + 3, right - 3, top + 11, 0x99ffffff);
        boolean subtitle = h >= 48;
        float titleScale = h >= 64 ? 2f : 1.5f;
        int titleY = top + (h - (int) (font.lineHeight * titleScale) - (subtitle ? 13 : 0)) / 2;
        graphics.pose().pushPose();
        graphics.pose().translate(left + pad + 4, titleY, 0);
        graphics.pose().scale(titleScale, titleScale, 1);
        graphics.drawString(font, title.copy().withStyle(style -> style.withBold(true)), 0, 0, 0xfffffef6);
        graphics.pose().popPose();
        if (subtitle) {
            int y = titleY + (int) (font.lineHeight * titleScale) + 5;
            graphics.fill(left + pad + 4, y + 3, left + pad + 17, y + 4, ACCENT);
            graphics.drawString(font, tr("subtitle"), left + pad + 22, y, ACCENT);
        }
    }

    private void drawFooter(GuiGraphics graphics) {
        graphics.fill(left, footerTop, right, bottom, 0xff0e1821);
        graphics.fill(left, footerTop, right, footerTop + 1, RULE);
        resetPage.active = rows.stream().anyMatch(row -> !row.field.atDefault());
        long errors = all.stream().filter(Field::invalid).count();
        long pending = changeCount();
        Component status = tr("pending", pending);
        int color = pending > 0 ? ACCENT : SOFT;
        if (errors > 0 || loadFailed || saveFailed) {
            status = loadFailed ? tr("readFailure") : saveFailed ? tr("saveFailure") : tr("errors", errors);
            color = ERROR;
        }
        int start = resetPage.getRight() + 2;
        int end = right - pad - (horizontal ? 111 : 143);
        String text = fit(font, status, end - start);
        graphics.drawString(font, text, (start + end - font.width(text)) / 2, (footerTop + bottom) / 2 - 4, color, false);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.enableScissor(contentX - 3, listTop, listRight + 3, footerTop);
        StreamsOptionRow pointed = null;
        for (var row : rows) {
            if (row.offset + row.height <= scroll || row.offset >= scroll + listHeight) continue;
            row.render(graphics, mouseX, mouseY, partialTick);
            if (mouseY >= listTop && mouseY < footerTop && row.overDescription(mouseX, mouseY)) pointed = row;
        }
        if (rows.isEmpty()) {
            graphics.drawCenteredString(font, tr("noMatch"), (contentX + listRight) / 2, listTop + 20, SOFT);
        }
        graphics.disableScissor();
        if (maxScroll() > 0) {
            int x = right - 6;
            graphics.fill(x, listTop, x + 3, footerTop, INPUT);
            graphics.fill(x, thumbTop(), x + 3, thumbTop() + thumbHeight(), dragging ? ACCENT : 0xff698392);
        }
        if (pointed != hovered) {
            hovered = pointed;
            hoverTime = Util.getMillis();
        }
        if (hovered != null && Util.getMillis() - hoverTime >= 460) {
            setTooltipForNextRenderPass(font.split(hovered.tooltip(draft.effectiveValue(hovered.field)),
                    Math.min(235, width - 35)));
        }
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        boolean inList = y >= listTop && y < footerTop;
        if (inList && button == 0 && maxScroll() > 0 && x >= right - 9 && x <= right) {
            dragging = true;
            dragOffset = y >= thumbTop() && y < thumbTop() + thumbHeight()
                    ? (int) y - thumbTop() : thumbHeight() / 2;
            dragTo(y);
            return true;
        }
        // A partly clipped row must never handle a click in the header or footer.
        if (!inList) {
            for (var row : rows) row.controls.forEach(widget -> widget.visible = false);
        }
        boolean handled = super.mouseClicked(x, y, button);
        if (!inList) {
            for (var row : rows) row.move(listTop, footerTop, scroll);
        }
        // The native click dispatcher focuses the button after its callback returns.
        if (invalidInput != null) {
            setFocused(invalidInput);
            invalidInput = null;
        }
        if (!handled) {
            clearFocus();
            if (inList && button == 0 && hovered != null && hovered.overDescription(x, y)) {
                hoverTime = Util.getMillis() - 460;
                return true;
            }
        }
        return handled;
    }

    private void dragTo(double mouseY) {
        scrollTo((int) Math.round((mouseY - listTop - dragOffset) * maxScroll() / (listHeight - thumbHeight())));
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (!dragging) return super.mouseDragged(x, y, button, dx, dy);
        dragTo(y);
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        dragging = false;
        return super.mouseReleased(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (horizontal && y >= bannerBottom && y < headerTop()) {
            nextGroup(dy > 0 || dx > 0 ? -1 : 1);
            return true;
        }
        if (x >= contentX - pad && x <= right && y >= listTop && y < footerTop) {
            scrollTo(scroll - (int) Math.round(dy * 31));
            return true;
        }
        return super.mouseScrolled(x, y, dx, dy);
    }

    @Override
    public boolean charTyped(char character, int modifiers) {
        if (character == '/' && !(getFocused() instanceof EditBox)) {
            setFocused(search);
            return true;
        }
        return super.charTyped(character, modifiers);
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (key == GLFW.GLFW_KEY_F && hasControlDown()) {
            setFocused(search);
            search.moveCursorToEnd(false);
            search.setHighlightPos(0);
            return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE && !query.isEmpty()) {
            search.setValue("");
            clearFocus();
            return true;
        }
        if (key == GLFW.GLFW_KEY_PAGE_UP || key == GLFW.GLFW_KEY_PAGE_DOWN) {
            scrollTo(scroll + (key == GLFW.GLFW_KEY_PAGE_UP ? -1 : 1) * (listHeight - 25));
            return true;
        }
        if (getFocused() instanceof EditBox input) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER || key == GLFW.GLFW_KEY_ESCAPE) {
                clearFocus();
                return true;
            }
            if (input != search && (key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN)) {
                for (var row : rows) {
                    if (row.number() == input) row.step(key == GLFW.GLFW_KEY_UP ? 1 : -1);
                }
                return true;
            }
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    private long changeCount() {
        return all.stream().filter(Field::changed).count();
    }

    private void confirmReset() {
        long count = rows.stream().filter(row -> !row.field.atDefault()).count();
        minecraft.setScreen(new StreamsMenuDialog(this, tr("resetTitle"), tr("resetMessage", count), tr("reset"),
                () -> rows.forEach(StreamsOptionRow::reset)));
    }

    @Override
    public void onClose() {
        long count = changeCount();
        if (count == 0) minecraft.setScreen(parent);
        else minecraft.setScreen(new StreamsMenuDialog(this, tr("discardTitle"), tr("discardMessage", count),
                tr("discard"), () -> minecraft.setScreen(parent)));
    }

    private void save() {
        saveFailed = false;
        for (Field field : all) {
            if (!field.invalid()) continue;
            if (rows.stream().noneMatch(row -> row.field == field)) choose(field.group);
            for (var row : rows) {
                if (row.field == field) {
                    scrollTo(row.offset);
                    if (minecraft.getLastInputType().isKeyboard()) setFocused(row.number());
                    else invalidInput = row.number();
                    break;
                }
            }
            return;
        }
        try {
            StreamsConfigFiles.save(draft.changes());
            minecraft.setScreen(parent);
        } catch (IOException | RuntimeException failure) {
            saveFailed = true;
            Constants.LOG.error("Failed to save Streams settings", failure);
        }
    }
}
