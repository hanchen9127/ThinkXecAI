package com.thinkxecai.controller;

import com.thinkxecai.common.ApiResponse;
import com.thinkxecai.model.vo.ToolPackVO;
import com.thinkxecai.service.ToolPackFacadeService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/tool-packs")
@RequiredArgsConstructor
public class ToolPackController {

    private final ToolPackFacadeService toolPackFacadeService;

    /** The packs an agent may list, as registered: a new pack is offered once its bean exists (ADR 083). */
    @GetMapping
    public ApiResponse<List<ToolPackVO>> listToolPacks() {
        return ApiResponse.success(toolPackFacadeService.listToolPacks());
    }

}
