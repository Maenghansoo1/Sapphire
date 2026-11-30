package com.sapphire.hawe.badge.service;

import com.sapphire.hawe.badge.dao.ChainAccountMapper;
import com.sapphire.hawe.badge.domain.UserChainAccount;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserChainAccountService {
	private final ChainAccountMapper mapper;
	private final UserAddressAllocator allocator;

	public UserChainAccountService(ChainAccountMapper mapper, UserAddressAllocator allocator) {
		this.mapper = mapper;
		this.allocator = allocator;
	}

	public Optional<String> findAddress(Long userId) {
		return Optional.ofNullable(mapper.findByUserId(userId)).map(UserChainAccount::address);
	}

	/**
	 * Commits independently of the caller; a caller rollback leaves the stable per-user mapping intact.
	 * Do not call while holding a write lock on this user's users row: the FK check waits for that lock.
	 */
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public String getOrCreateAddress(Long userId) {
		var existing = mapper.findByUserId(userId);
		if (existing != null) return existing.address();
		for (int attempt = 0; attempt < 5; attempt++) {
			String address = allocator.allocate();
			try {
				mapper.insert(userId, address);
				return address;
			} catch (DuplicateKeyException duplicate) {
				var winner = mapper.findByUserId(userId);
				if (winner != null) return winner.address();
			}
		}
		throw new IllegalStateException("익명 주소 할당 실패");
	}
}
