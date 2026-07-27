package yfernandoDev.jbank.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import yfernandoDev.jbank.entities.Transfer;

import java.util.UUID;

public interface TransferRepository extends JpaRepository<Transfer, UUID> {
}
