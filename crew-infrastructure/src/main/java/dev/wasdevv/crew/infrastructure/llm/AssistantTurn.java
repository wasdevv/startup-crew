package dev.wasdevv.crew.infrastructure.llm;

import com.anthropic.models.beta.messages.BetaContentBlock;
import com.anthropic.models.beta.messages.BetaMessage;
import com.anthropic.models.beta.messages.BetaMessageParam;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

final class AssistantTurn {

    private AssistantTurn() {}

    static BetaMessageParam param(List<BetaContentBlock> blocks) {
        return BetaMessageParam.ofAssistantOfContentBlockParams(
                blocks.stream().map(BetaContentBlock::toParam).toList());
    }

    static List<BetaContentBlock> replayable(BetaMessage message) {
        List<BetaContentBlock> blocks = message.content();
        int boundary = lastFallback(blocks);
        if (boundary < 0) {
            return blocks;
        }
        Set<String> answered = blocks.stream()
                .flatMap(block -> block.toolUseId().stream())
                .collect(Collectors.toSet());
        List<BetaContentBlock> kept = new ArrayList<>();
        for (int index = 0; index < blocks.size(); index++) {
            if (index >= boundary || survivesFallback(blocks.get(index), answered)) {
                kept.add(blocks.get(index));
            }
        }
        return kept;
    }

    private static boolean survivesFallback(BetaContentBlock block, Set<String> answered) {
        return block.isText()
                || block.isFallback()
                || block.isWebSearchToolResult()
                || block.isWebFetchToolResult()
                || block.serverToolUse().filter(call -> answered.contains(call.id())).isPresent();
    }

    private static int lastFallback(List<BetaContentBlock> blocks) {
        for (int index = blocks.size() - 1; index >= 0; index--) {
            if (blocks.get(index).isFallback()) {
                return index;
            }
        }
        return -1;
    }
}
