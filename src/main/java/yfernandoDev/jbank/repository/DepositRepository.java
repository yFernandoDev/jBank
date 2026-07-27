package yfernandoDev.jbank.repository;


import org.springframework.data.jpa.repository.JpaRepository;
import yfernandoDev.jbank.entities.Deposit;

import java.util.UUID;

public interface DepositRepository extends JpaRepository<Deposit, UUID> {
}
