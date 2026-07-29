package com.signsage.backend.repository;

import com.signsage.backend.entity.AgentMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface AgentMessageRepository extends JpaRepository<AgentMessage, Long> {

    List<AgentMessage> findTop20ByUserIdOrderByCreatedAtDesc(Long userId);

    List<AgentMessage> findByUserIdOrderByCreatedAtAsc(Long userId);

    void deleteByUserId(Long userId);
}
