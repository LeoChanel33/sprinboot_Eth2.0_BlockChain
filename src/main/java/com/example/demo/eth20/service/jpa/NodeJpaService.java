package com.example.demo.eth20.service.jpa;

import com.example.demo.common.CommonFunctions;
import com.example.demo.common.response.ResponseCode;
import com.example.demo.common.response.ResponseCodes;
import org.springframework.beans.factory.annotation.Autowired;

import com.example.demo.eth20.entity.BlockchainNode;
import com.example.demo.eth20.repository.BlockchainNodeRepository;
import java.net.URI;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional
public class NodeJpaService {
    @Autowired
    private CommonFunctions commonFunctions;

    /** Shared response-code Bean injected by Spring at startup. */
    private final ResponseCodes responseCodes;

    private final BlockchainNodeRepository repository;

    public BlockchainNode register(String nodeId, String rpcUrl, Long chainId) {
        nodeId = commonFunctions.text(nodeId, "nodeId", 64);
        rpcUrl = commonFunctions.text(rpcUrl, "rpcUrl", 2048);
        URI uri = URI.create(rpcUrl);
        if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                || uri.getHost() == null || uri.getUserInfo() != null) {
            throw new IllegalArgumentException("rpcUrl must be an HTTP(S) URL without credentials");
        }
        if (chainId == null || chainId <= 0) throw new IllegalArgumentException("chainId must be positive");
        if (repository.existsByNodeId(nodeId)) {
            throw responseCodes.exception(ResponseCode.NODE_ALREADY_REGISTERED);
        }
        return repository.save(new BlockchainNode(nodeId, rpcUrl, chainId));
    }

    @Transactional(readOnly = true)
    public BlockchainNode get(String nodeId) {
        return repository.findByNodeId(commonFunctions.text(nodeId, "nodeId", 64))
                .orElseThrow(() -> responseCodes.exception(ResponseCode.NODE_NOT_FOUND));
    }

    public BlockchainNode updateStatus(String nodeId, BlockchainNode.Status status) {
        if (status == null) throw new IllegalArgumentException("status is required");
        BlockchainNode node = get(nodeId);
        node.updateStatus(status);
        return node;
    }
}
