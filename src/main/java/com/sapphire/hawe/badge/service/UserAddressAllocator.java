package com.sapphire.hawe.badge.service;

public interface UserAddressAllocator {
	/** Returns only an EIP-55 address; never returns or retains the private key. */
	String allocate();
}
