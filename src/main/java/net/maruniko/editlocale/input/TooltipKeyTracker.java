package net.maruniko.editlocale.input;

import com.mojang.datafixers.util.Either;
import net.maruniko.editlocale.gui.InlineTranslationOverlay;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 画面上に描画されているツールチップから ItemStack・翻訳キー一覧・プレビュー用テキスト行を自動捕捉するトラッカー。
 * RenderTooltipEvent.GatherComponents を利用することで、バニラ/MODインベントリだけでなく
 * JEI・EMI・REI やアイテム以外のGUIツールチップ、さらに Shift 押下で展開される詳細ツールチップにも対応する。
 */
public final class TooltipKeyTracker {
    public static final TooltipKeyTracker INSTANCE = new TooltipKeyTracker();

    // 同一アイテムに対して Shift 押下前後のツールチップキーを統合保持する猶予時間
    private static final long SAME_ITEM_MERGE_WINDOW_MS = 2500L;

    private volatile TooltipSnapshot lastSnapshot;

    private TooltipKeyTracker() {
    }

    public record TooltipSnapshot(
            ItemStack itemStack,
            List<String> translationKeys,
            List<FormattedText> previewLines,
            long capturedAtMillis
    ) {
    }

    public static void onGatherTooltipComponents(RenderTooltipEvent.GatherComponents event) {
        if (InlineTranslationOverlay.INSTANCE.isActive()) {
            return;
        }
        INSTANCE.capture(event.getItemStack(), event.getTooltipElements());
    }

    public static void onScreenClosing(ScreenEvent.Closing event) {
        INSTANCE.clear();
    }

    public void clear() {
        this.lastSnapshot = null;
    }

    public Optional<TooltipSnapshot> getRecentSnapshot(long maxAgeMillis) {
        TooltipSnapshot snap = this.lastSnapshot;
        if (snap == null) {
            return Optional.empty();
        }
        if (Util.getMillis() - snap.capturedAtMillis() > maxAgeMillis) {
            return Optional.empty();
        }
        if (snap.translationKeys().isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(snap);
    }

    private void capture(ItemStack itemStack, List<Either<FormattedText, TooltipComponent>> elements) {
        long now = Util.getMillis();
        Set<String> keys = new LinkedHashSet<>();
        List<FormattedText> lines = new ArrayList<>();

        ItemStack stackCopy = (itemStack != null && !itemStack.isEmpty()) ? itemStack.copy() : ItemStack.EMPTY;
        if (!stackCopy.isEmpty()) {
            addIfValid(keys, stackCopy.getDescriptionId());
        }

        for (Either<FormattedText, TooltipComponent> element : elements) {
            element.left().ifPresent(formattedText -> {
                lines.add(formattedText);
                if (formattedText instanceof Component component) {
                    collectKeys(component, keys);
                }
            });
        }

        if (keys.isEmpty()) {
            return;
        }

        // 同一アイテムの直近スナップショットがあればキーをマージ（Shift押下で開いた詳細ツールチップを優先保持）
        TooltipSnapshot prev = this.lastSnapshot;
        if (prev != null
                && !stackCopy.isEmpty()
                && !prev.itemStack().isEmpty()
                && (now - prev.capturedAtMillis()) <= SAME_ITEM_MERGE_WINDOW_MS
                && ItemStack.isSameItemSameComponents(stackCopy, prev.itemStack())) {
            Set<String> merged = new LinkedHashSet<>(prev.translationKeys());
            merged.addAll(keys);
            List<FormattedText> bestLines = lines.size() >= prev.previewLines().size()
                    ? List.copyOf(lines)
                    : prev.previewLines();
            this.lastSnapshot = new TooltipSnapshot(stackCopy, List.copyOf(merged), bestLines, now);
            return;
        }

        this.lastSnapshot = new TooltipSnapshot(stackCopy, List.copyOf(keys), List.copyOf(lines), now);
    }

    /**
     * スロットから直接取得した ItemStack に対し、アイテム名およびツールチップ行の全翻訳キーとプレビュー行を抽出するフォールバック。
     */
    public static TooltipSnapshot captureFromItemStack(Minecraft mc, ItemStack stack) {
        Set<String> keys = new LinkedHashSet<>();
        List<FormattedText> previewLines = new ArrayList<>();
        if (stack == null || stack.isEmpty()) {
            return new TooltipSnapshot(ItemStack.EMPTY, List.of(), List.of(), Util.getMillis());
        }
        ItemStack copy = stack.copy();
        addIfValid(keys, copy.getDescriptionId());

        try {
            Item.TooltipContext context = mc.level != null
                    ? Item.TooltipContext.of(mc.level)
                    : Item.TooltipContext.EMPTY;
            TooltipFlag flag = mc.options.advancedItemTooltips
                    ? TooltipFlag.Default.ADVANCED
                    : TooltipFlag.Default.NORMAL;
            List<Component> lines = copy.getTooltipLines(context, mc.player, flag);
            for (Component line : lines) {
                previewLines.add(line);
                collectKeys(line, keys);
            }
        } catch (Exception ignored) {
            previewLines.add(Component.translatable(copy.getDescriptionId()));
        }
        return new TooltipSnapshot(copy, List.copyOf(keys), List.copyOf(previewLines), Util.getMillis());
    }

    private static void collectKeys(Component component, Set<String> out) {
        if (component == null) {
            return;
        }
        if (component.getContents() instanceof TranslatableContents translatable) {
            addIfValid(out, translatable.getKey());
            for (Object arg : translatable.getArgs()) {
                if (arg instanceof Component argComponent) {
                    collectKeys(argComponent, out);
                }
            }
        }
        for (Component sibling : component.getSiblings()) {
            collectKeys(sibling, out);
        }
    }

    private static void addIfValid(Set<String> out, String key) {
        if (key != null && !key.isBlank()) {
            out.add(key);
        }
    }
}
