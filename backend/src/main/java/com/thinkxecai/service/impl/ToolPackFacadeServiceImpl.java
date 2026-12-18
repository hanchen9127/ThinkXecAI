package com.thinkxecai.service.impl;

import com.thinkxecai.datatool.DataToolPackRegistry;
import com.thinkxecai.model.vo.ToolPackToolVO;
import com.thinkxecai.model.vo.ToolPackVO;
import com.thinkxecai.service.ToolPackFacadeService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class ToolPackFacadeServiceImpl implements ToolPackFacadeService {

    private final DataToolPackRegistry packs;

    @Override
    public List<ToolPackVO> listToolPacks() {
        return packs.list().stream()
                .map(pack -> new ToolPackVO(pack.name(), pack.label(), pack.description(), pack.tools().stream()
                        .map(tool -> new ToolPackToolVO(tool.name(), tool.group(), tool.description()))
                        .toList()))
                .toList();
    }

}
