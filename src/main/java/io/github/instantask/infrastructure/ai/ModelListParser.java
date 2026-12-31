package io.github.instantask.infrastructure.ai;

import io.github.instantask.domain.model.AiModelInfo;
import java.util.List;

public interface ModelListParser {

    List<AiModelInfo> parse(String jsonBody);
}
