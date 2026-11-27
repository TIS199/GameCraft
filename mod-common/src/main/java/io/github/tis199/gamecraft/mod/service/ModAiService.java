package io.github.tis199.gamecraft.mod.service;

import io.github.tis199.gamecraft.api.AiRequest;
import io.github.tis199.gamecraft.api.AiResponse;
import io.github.tis199.gamecraft.api.AiService;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** Default disabled AI text service for Fabric & NeoForge servers. */
public final class ModAiService implements AiService {
    @Override
    public boolean isEnabled() {
        return false;
    }

    @Override
    public CompletionStage<AiResponse> generate(AiRequest request) {
        return CompletableFuture.failedFuture(new IllegalStateException("AI text service is disabled"));
    }
}
