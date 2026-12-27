package me.stormgrizli.stormcoreplugin.dialog;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;

import java.util.ArrayList;
import java.util.List;

/**
 * Progressively reveals an Adventure {@link Component} by visible character
 * count, preserving the full style tree — colors, decorations, gradients,
 * hover events, click events — instead of flattening to plain text and
 * reapplying a single top-level style.
 */
public final class ComponentTruncator {

    private ComponentTruncator() {
    }

    public static Component truncate(final Component input, final int maxVisibleChars) {
        final int[] remaining = {Math.max(0, maxVisibleChars)};
        final Component result = truncateNode(input, remaining);
        return result != null ? result : Component.empty().style(input.style());
    }

    private static Component truncateNode(final Component node, final int[] remaining) {
        if (remaining[0] <= 0) {
            return null;
        }

        final Component self;
        if (node instanceof TextComponent text) {
            final String content = text.content();
            if (content.isEmpty()) {
                self = Component.empty().style(node.style());
            } else if (content.length() <= remaining[0]) {
                remaining[0] -= content.length();
                self = Component.text(content).style(node.style());
            } else {
                final String cut = content.substring(0, remaining[0]);
                remaining[0] = 0;
                return Component.text(cut).style(node.style());
            }
        } else {
            self = node.children(List.of());
        }

        if (remaining[0] <= 0) {
            return self;
        }

        final List<Component> keptChildren = new ArrayList<>();
        for (final Component child : node.children()) {
            if (remaining[0] <= 0) {
                break;
            }
            final Component truncatedChild = truncateNode(child, remaining);
            if (truncatedChild != null) {
                keptChildren.add(truncatedChild);
            }
        }

        return self.children(keptChildren);
    }
}