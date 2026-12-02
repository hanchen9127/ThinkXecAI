package com.thinkxecai.controller;

import com.thinkxecai.common.ApiResponse;
import com.thinkxecai.model.vo.RagModeVO;
import com.thinkxecai.service.RagModeFacadeService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/rag-modes")
@RequiredArgsConstructor
public class RagModeController {

    private final RagModeFacadeService ragModeFacadeService;

    /**
     * The modes an agent may store, as the agent form offers them (ADR 071): only registered ones, so a mode is
     * offered once its bean exists, with no change to the frontend.
     */
    @GetMapping
    public ApiResponse<List<RagModeVO>> listRagModes() {
        return ApiResponse.success(ragModeFacadeService.listRagModes());
    }

}
