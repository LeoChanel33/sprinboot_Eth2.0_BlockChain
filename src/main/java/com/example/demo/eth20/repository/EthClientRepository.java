package com.example.demo.eth20.repository;
import com.example.demo.eth20.entity.EthClient;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDate;
import java.util.List;

public interface EthClientRepository extends JpaRepository<EthClient, Integer> {
    @Query("""
            select client from EthClient client
            where client.certification = false
              and (:date is null or client.createDate = :date)
            order by case when client.createDate is null then 1 else 0 end,
                     client.createDate asc, client.id asc
            """)
    List<EthClient> findPendingClients(@Param("date") LocalDate date);

    boolean existsByMailIgnoreCase(String mail);
    boolean existsByMailIgnoreCaseAndIdNot(String mail, Integer id);
    boolean existsByAccount(String account);
    boolean existsByAccountAndIdNot(String account, Integer id);
}