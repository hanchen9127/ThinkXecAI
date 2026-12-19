package com.thinkxecai.service.impl;

import com.thinkxecai.model.vo.RagModeVO;
import com.thinkxecai.rag.mode.RagModeRegistry;
import com.thinkxecai.service.RagModeFacadeService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class RagModeFacadeServiceImpl implements RagModeFacadeService {

    private final RagModeRegistry ragModes;
    private final RagModeCatalog catalog;

    @Override
    public List<RagModeVO> listRagModes() {
        return ragModes.list().stream()
                .map(mode -> new RagModeVO(mode.name(), mode.label(), mode.description(),
                        mode.name().equals(catalog.defaultMode()), mode.offersDataToolPacks()))
                .toList();
    }

}
