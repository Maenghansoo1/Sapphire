import { expect } from "chai";
import { network } from "hardhat";

const { ethers, networkHelpers } = await network.create();
const BASE = "https://api.example.test/badges/meta/";

async function fixture() {
  const [deployer, admin, minter, alice, bob, stranger] = await ethers.getSigners();
  const badge = await ethers.deployContract("HaweBadge", ["HA'WE", "HAWE", BASE, admin.address], deployer);
  const role = await badge.MINTER_ROLE();
  const adminRole = await badge.DEFAULT_ADMIN_ROLE();
  await badge.connect(admin).grantRole(role, minter.address);
  return { badge, deployer, admin, minter, alice, bob, stranger, role, adminRole };
}

describe("HaweBadge", function () {
  it("assigns only explicit roles and rejects a zero admin", async function () {
    const { badge, deployer, admin, minter, alice, bob, stranger, role, adminRole } = await networkHelpers.loadFixture(fixture);
    expect(await badge.name()).to.equal("HA'WE");
    expect(await badge.symbol()).to.equal("HAWE");
    for (const account of [deployer, admin, minter, alice, bob, stranger]) {
      expect(await badge.hasRole(adminRole, account.address)).to.equal(account === admin);
      expect(await badge.hasRole(role, account.address)).to.equal(account === minter);
    }
    await expect(ethers.deployContract("HaweBadge", ["HA'WE", "HAWE", BASE, ethers.ZeroAddress]))
      .to.be.revertedWithCustomError(badge, "ZeroAddress");
  });

  it("issues sequential IDs, metadata and exact issuance/lock events", async function () {
    const { badge, minter, alice, bob } = await networkHelpers.loadFixture(fixture);
    for (const [index, [recipient, code]] of [[alice, "FIRST_SUBMISSION"], [bob, "FIRST_SUBMISSION"], [alice, "STREAK_7"]].entries()) {
      const id = BigInt(index + 1);
      expect(await badge.connect(minter).mint.staticCall(recipient.address, code)).to.equal(id);
      const tx = await badge.connect(minter).mint(recipient.address, code);
      const receipt = await tx.wait();
      const block = await ethers.provider.getBlock(receipt.blockNumber);
      await expect(tx).to.emit(badge, "BadgeIssued").withArgs(recipient.address, id, code, block.timestamp);
      await expect(tx).to.emit(badge, "Locked").withArgs(id);
      expect(await badge.ownerOf(id)).to.equal(recipient.address);
      expect(await badge.locked(id)).to.equal(true);
      expect(await badge.badgeCodeOf(id)).to.equal(code);
      expect(await badge.issuedAtOf(id)).to.equal(BigInt(block.timestamp));
      expect(await badge.has(recipient.address, code)).to.equal(true);
      expect(await badge.tokenIdOf(recipient.address, code)).to.equal(id);
    }
    await expect(badge.connect(minter).mint(alice.address, "FIRST_SUBMISSION"))
      .to.be.revertedWithCustomError(badge, "AlreadyIssued").withArgs(alice.address, "FIRST_SUBMISSION");
    expect(await badge.has(bob.address, "STREAK_7")).to.equal(false);
    expect(await badge.tokenIdOf(bob.address, "STREAK_7")).to.equal(0n);
  });

  it("validates recipients and byte-level code boundaries", async function () {
    const { badge, minter, alice } = await networkHelpers.loadFixture(fixture);
    await expect(badge.connect(minter).mint(ethers.ZeroAddress, "FIRST_SUBMISSION"))
      .to.be.revertedWithCustomError(badge, "ZeroAddress");
    for (const code of ["", "A".repeat(41), "first", "A/B", "A.json", "A B", "A-B", "배지", "A\u0000", "@", "[", ":"]) {
      await expect(badge.connect(minter).mint(alice.address, code)).to.be.revertedWithCustomError(badge, "InvalidBadgeCode");
    }
    for (const code of ["A", "Z_09", "A".repeat(40)]) {
      await badge.connect(minter).mint(alice.address, code);
      expect(await badge.has(alice.address, code)).to.equal(true);
    }
  });

  it("mints to a contract without requiring an ERC721 receiver callback", async function () {
    const { badge, minter } = await networkHelpers.loadFixture(fixture);
    await badge.connect(minter).mint(await badge.getAddress(), "FIRST_SUBMISSION");
    expect(await badge.ownerOf(1)).to.equal(await badge.getAddress());
  });

  it("enforces separate mint/burn and administration roles, including revocation", async function () {
    const { badge, deployer, admin, minter, alice, stranger, role, adminRole } = await networkHelpers.loadFixture(fixture);
    await badge.connect(minter).mint(alice.address, "FIRST_SUBMISSION");
    for (const account of [deployer, stranger, alice, admin]) {
      for (const call of [() => badge.connect(account).mint(alice.address, "STREAK_7"), () => badge.connect(account).burn(1)]) {
        await expect(call()).to.be.revertedWithCustomError(badge, "AccessControlUnauthorizedAccount").withArgs(account.address, role);
      }
    }
    for (const account of [deployer, stranger, alice, minter]) {
      await expect(badge.connect(account).setBaseURI("new/"))
        .to.be.revertedWithCustomError(badge, "AccessControlUnauthorizedAccount").withArgs(account.address, adminRole);
      await expect(badge.connect(account).grantRole(role, stranger.address))
        .to.be.revertedWithCustomError(badge, "AccessControlUnauthorizedAccount").withArgs(account.address, adminRole);
    }
    await badge.connect(admin).revokeRole(role, minter.address);
    await expect(badge.connect(minter).mint(alice.address, "STREAK_7"))
      .to.be.revertedWithCustomError(badge, "AccessControlUnauthorizedAccount").withArgs(minter.address, role);
    await expect(badge.connect(minter).burn(1))
      .to.be.revertedWithCustomError(badge, "AccessControlUnauthorizedAccount").withArgs(minter.address, role);
  });

  it("blocks every transfer and approval route for owners, admins, minters and strangers", async function () {
    const { badge, admin, minter, alice, bob, stranger } = await networkHelpers.loadFixture(fixture);
    await badge.connect(minter).mint(alice.address, "FIRST_SUBMISSION");
    for (const account of [alice, admin, minter, stranger]) {
      const connected = badge.connect(account);
      const calls = [
        () => connected.transferFrom(alice.address, bob.address, 1),
        () => connected["safeTransferFrom(address,address,uint256)"](alice.address, bob.address, 1),
        () => connected["safeTransferFrom(address,address,uint256,bytes)"](alice.address, bob.address, 1, "0x1234"),
        () => connected.approve(bob.address, 1),
        () => connected.setApprovalForAll(bob.address, true),
        () => connected.setApprovalForAll(bob.address, false),
      ];
      for (const call of calls) await expect(call()).to.be.revertedWithCustomError(badge, "Soulbound");
      expect(await badge.ownerOf(1)).to.equal(alice.address);
      expect(await badge.getApproved(1)).to.equal(ethers.ZeroAddress);
      expect(await badge.isApprovedForAll(account.address, bob.address)).to.equal(false);
    }
  });

  it("burns issuance state, rejects missing tokens and reissues with a fresh ID", async function () {
    const { badge, minter, alice } = await networkHelpers.loadFixture(fixture);
    await badge.connect(minter).mint(alice.address, "FIRST_SUBMISSION");
    await expect(badge.connect(minter).burn(1)).to.emit(badge, "BadgeBurned").withArgs(1);
    for (const id of [1, 999]) {
      for (const view of ["ownerOf", "locked", "badgeCodeOf", "issuedAtOf", "tokenURI"]) {
        await expect(badge[view](id)).to.be.revertedWithCustomError(badge, "ERC721NonexistentToken").withArgs(id);
      }
      await expect(badge.connect(minter).burn(id)).to.be.revertedWithCustomError(badge, "ERC721NonexistentToken").withArgs(id);
    }
    expect(await badge.has(alice.address, "FIRST_SUBMISSION")).to.equal(false);
    expect(await badge.tokenIdOf(alice.address, "FIRST_SUBMISSION")).to.equal(0n);
    await badge.connect(minter).mint(alice.address, "FIRST_SUBMISSION");
    expect(await badge.tokenIdOf(alice.address, "FIRST_SUBMISSION")).to.equal(2n);
    expect(await badge.ownerOf(2)).to.equal(alice.address);
  });

  it("keeps owner/global enumeration consistent after a middle token is burned", async function () {
    const { badge, minter, alice, bob } = await networkHelpers.loadFixture(fixture);
    expect(await badge.tokensOfOwner(bob.address)).to.deep.equal([]);
    for (const code of ["FIRST_SUBMISSION", "STREAK_7", "STREAK_30"]) await badge.connect(minter).mint(alice.address, code);
    expect(await badge.totalSupply()).to.equal(3n);
    await badge.connect(minter).burn(2);
    expect(await badge.balanceOf(alice.address)).to.equal(2n);
    expect(await badge.totalSupply()).to.equal(2n);
    expect(await badge.tokensOfOwner(alice.address)).to.have.members([1n, 3n]);
    expect([await badge.tokenOfOwnerByIndex(alice.address, 0), await badge.tokenOfOwnerByIndex(alice.address, 1)]).to.have.members([1n, 3n]);
    expect([await badge.tokenByIndex(0), await badge.tokenByIndex(1)]).to.have.members([1n, 3n]);
  });

  it("advertises all required standard interfaces", async function () {
    const { badge } = await networkHelpers.loadFixture(fixture);
    for (const id of ["0x01ffc9a7", "0x80ac58cd", "0x780e9d63", "0x5b5e139f", "0x7965db0b", "0xb45a3c0e"]) {
      expect(await badge.supportsInterface(id), id).to.equal(true);
    }
    expect(await badge.supportsInterface("0xffffffff")).to.equal(false);
  });

  it("updates metadata URIs of existing tokens by badge code", async function () {
    const { badge, admin, minter, alice } = await networkHelpers.loadFixture(fixture);
    await badge.connect(minter).mint(alice.address, "FIRST_SUBMISSION");
    expect(await badge.baseURI()).to.equal(BASE);
    expect(await badge.tokenURI(1)).to.equal(`${BASE}FIRST_SUBMISSION.json`);
    const next = "https://api.example.test/v2/badges/meta/";
    await expect(badge.connect(admin).setBaseURI(next)).to.emit(badge, "BaseURIChanged").withArgs(next);
    expect(await badge.baseURI()).to.equal(next);
    expect(await badge.tokenURI(1)).to.equal(`${next}FIRST_SUBMISSION.json`);
  });

  it("preserves original ownership and supply across 200 seeded random operations", async function () {
    const { badge, admin, minter, alice, bob, stranger } = await networkHelpers.loadFixture(fixture);
    const accounts = [admin, minter, alice, bob, stranger];
    const live = new Map();
    let nextId = 1n;
    let state = 5192;
    const random = (n) => {
      state = (Math.imul(state, 1664525) + 1013904223) >>> 0;
      return Math.floor((state / 0x100000000) * n);
    };
    const counts = Array(7).fill(0);
    let minted = 0;
    let burned = 0;
    for (let step = 0; step < 200; step++) {
      const operation = random(7);
      counts[operation]++;
      const actor = accounts[random(accounts.length)];
      const recipient = accounts[random(accounts.length)];
      const id = BigInt(1 + random(Number(nextId)));
      const code = `BADGE_${random(5)}`;
      const connected = badge.connect(actor);
      let succeeded = false;
      try {
        let tx;
        switch (operation) {
          case 0: tx = await connected.mint(recipient.address, code); break;
          case 1: tx = await connected.burn(id); break;
          case 2: tx = await connected.transferFrom(alice.address, recipient.address, id); break;
          case 3: tx = await connected.approve(recipient.address, id); break;
          case 4: tx = await connected.setApprovalForAll(recipient.address, random(2) === 1); break;
          case 5: tx = await connected["safeTransferFrom(address,address,uint256)"](alice.address, recipient.address, id); break;
          case 6: tx = await connected["safeTransferFrom(address,address,uint256,bytes)"](alice.address, recipient.address, id, "0xab"); break;
        }
        await tx.wait();
        succeeded = true;
      } catch (error) {
        // Ignore contract reverts, but never hide infrastructure or test failures.
        if (!/revert/i.test(error.message)) throw error;
      }
      if (succeeded && operation === 0) {
        live.set(nextId++, recipient.address);
        minted++;
      } else if (succeeded && operation === 1) {
        live.delete(id);
        burned++;
      } else if (succeeded) {
        expect.fail("A transfer or approval unexpectedly succeeded");
      }
      for (const [tokenId, owner] of live) expect(await badge.ownerOf(tokenId)).to.equal(owner);
      const balances = await Promise.all(accounts.map((account) => badge.balanceOf(account.address)));
      expect(balances.reduce((sum, balance) => sum + balance, 0n)).to.equal(await badge.totalSupply());
      expect(await badge.totalSupply()).to.equal(BigInt(live.size));
    }
    expect(counts.every((count) => count > 0)).to.equal(true);
    expect(minted).to.be.greaterThan(0);
    expect(burned).to.be.greaterThan(0);
  });

  it("reports illustrative mint and burn gas", async function () {
    const { badge, minter, alice } = await networkHelpers.loadFixture(fixture);
    const mint = await (await badge.connect(minter).mint(alice.address, "FIRST_SUBMISSION")).wait();
    const burn = await (await badge.connect(minter).burn(1)).wait();
    console.log(`    Gas reference: mint=${mint.gasUsed}, burn=${burn.gasUsed}`);
  });
});
