package com.thinkxecai.service;

import com.thinkxecai.model.vo.ToolPackVO;

import java.util.List;

/** The data tool packs agents can list in {@code allowedToolPacks} (ADR 083). */
public interface ToolPackFacadeService {

    /** Every registered pack, sorted by name, each with its tools in the pack's order. */
    List<ToolPackVO> listToolPacks();

}
