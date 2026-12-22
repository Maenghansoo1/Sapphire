import { expect } from "chai";
import { network, artifacts } from "hardhat";
import { mkdtemp, readFile, readdir, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { abiHash, chainRoot, deployBadge, rotateMinter, serializeAbi, validateBaseURI, networkSettings } from "../scripts/lib/badge-deploy.js";

const { ethers } = await network.create();
const BASE = "http://localhost:8080/badges/meta/";
describe("Badge deployment tooling", function () {
  let outDir, deployer, minter, replacement, alice, options;
  beforeEach(async function () {
    outDir = await mkdtemp(join(tmpdir(), "hawe-deploy-"));
    [deployer, minter, replacement, alice] = await ethers.getSigners();
    options = { ethers, networkName: "localhost", expectedChainId: 31337n, deployer,
      minterAddress: minter.address, baseURI: BASE, outDir };
  });
  afterEach(async function () { await rm(outDir, { recursive: true, force: true }); });
  const read = (dir) => readFile(join(dir, "local.json"), "utf8").then(JSON.parse);

  it("deploys, records exact public fields and allows only the minter to issue", async function () {
    const record = await deployBadge(options);
    expect(await read(outDir)).to.deep.equal(record);
    expect(Object.keys(record).sort()).to.deep.equal(["network", "chainId", "address", "deployer", "minter", "deployedAt", "blockNumber", "txHash", "baseURI", "tokenName", "tokenSymbol", "abiHash", "updatedAt"].sort());
    expect(record.network).to.equal("localhost");
    expect(record.chainId).to.equal(31337);
    expect(record.blockNumber).to.be.a("number");
    expect(record.txHash).to.match(/^0x[0-9a-f]{64}$/);
    for (const key of ["address", "deployer", "minter"]) expect(record[key]).to.equal(ethers.getAddress(record[key]));
    for (const key of ["deployedAt", "updatedAt"]) expect(new Date(record[key]).toISOString()).to.equal(record[key]);
    expect(record.tokenName).to.equal("HAWE Badge");
    expect(record.tokenSymbol).to.equal("HAWEB");
    expect(record.baseURI).to.equal(BASE);
    expect(record.abiHash).to.equal(abiHash(await readFile(join(chainRoot, "abi/HaweBadge.json"))));
    const badge = await ethers.getContractAt("HaweBadge", record.address, minter);
    const role = await badge.MINTER_ROLE();
    expect(await badge.hasRole(await badge.DEFAULT_ADMIN_ROLE(), deployer.address)).to.equal(true);
    expect(await badge.hasRole(role, deployer.address)).to.equal(false);
    expect(await badge.hasRole(role, minter.address)).to.equal(true);
    await badge.mint(alice.address, "FIRST_SUBMISSION");
    expect(await badge.tokenURI(1)).to.equal(`${BASE}FIRST_SUBMISSION.json`);
  });

  it("rejects invalid inputs before any transaction or output", async function () {
    const nonce = await ethers.provider.getTransactionCount(deployer.address);
    for (const changes of [{ minterAddress: deployer.address }, { minterAddress: "bad" }, { minterAddress: ethers.ZeroAddress },
      { baseURI: "https://example.test/meta" }, { baseURI: "ftp://example.test/" }, { tokenName: " " }, { tokenSymbol: "" }]) {
      await expect(deployBadge({ ...options, ...changes })).to.be.rejected;
    }
    expect(await ethers.provider.getTransactionCount(deployer.address)).to.equal(nonce);
    expect(await readdir(outDir)).to.deep.equal([]);
  });

  it("rejects chain mismatch and unfunded signers without records", async function () {
    await expect(deployBadge({ ...options, expectedChainId: 84532n })).to.be.rejectedWith("chain ID 31337 differs from expected 84532");
    const unfunded = { getAddress: async () => "0x0000000000000000000000000000000000001234" };
    await expect(deployBadge({ ...options, deployer: unfunded })).to.be.rejectedWith("faucet");
    expect(await readdir(outDir)).to.deep.equal([]);
  });

  it("resumes a partial deployment without deploying again and is idempotent", async function () {
    const badge = await ethers.deployContract("HaweBadge", ["HAWE Badge", "HAWEB", BASE, deployer.address], deployer);
    const existingAddress = await badge.getAddress();
    const nonce = await ethers.provider.getTransactionCount(deployer.address);
    const record = await deployBadge({ ...options, existingAddress });
    expect(record.address).to.equal(existingAddress);
    expect(record.deployedAt).to.equal(null);
    expect(record.blockNumber).to.equal(null);
    expect(record.txHash).to.equal(null);
    expect(await ethers.provider.getTransactionCount(deployer.address)).to.equal(nonce + 1);
    await deployBadge({ ...options, existingAddress });
    expect(await ethers.provider.getTransactionCount(deployer.address)).to.equal(nonce + 1);
    expect(await readdir(outDir)).to.deep.equal(["local.json"]);
    await expect(deployBadge({ ...options, existingAddress: alice.address })).to.be.rejectedWith("no code");
  });

  it("preserves original provenance when resuming a recorded deployment", async function () {
    const first = await deployBadge(options);
    const resumed = await deployBadge({ ...options, existingAddress: first.address });
    for (const field of ["deployedAt", "blockNumber", "txHash"]) expect(resumed[field]).to.equal(first[field]);
    await expect(deployBadge({ ...options, existingAddress: first.address, baseURI: "https://wrong.test/" })).to.be.rejectedWith("metadata");
    expect(await read(outDir)).to.deep.equal(resumed);
    expect(await readdir(outDir)).to.deep.equal(["local.json"]);
  });

  it("archives a different deployment before replacing its record during resume", async function () {
    const first = await deployBadge(options);
    const badge = await ethers.deployContract("HaweBadge", ["HAWE Badge", "HAWEB", BASE, deployer.address], deployer);
    const existingAddress = await badge.getAddress();
    await expect(deployBadge({ ...options, existingAddress, deployer: alice })).to.be.rejectedWith("Signer is not contract admin.");
    expect(await readdir(outDir)).to.deep.equal(["local.json"]);
    expect(await read(outDir)).to.deep.equal(first);
    const resumed = await deployBadge({ ...options, existingAddress });
    expect(resumed.address).to.equal(existingAddress);
    for (const field of ["deployedAt", "blockNumber", "txHash"]) expect(resumed[field]).to.equal(null);
    const history = await readdir(join(outDir, "history"));
    expect(history).to.have.length(1);
    expect(JSON.parse(await readFile(join(outDir, "history", history[0]), "utf8"))).to.deep.equal(first);
    expect(await read(outDir)).to.deep.equal(resumed);
    await deployBadge({ ...options, existingAddress });
    expect(await readdir(join(outDir, "history"))).to.deep.equal(history);
  });

  it("classifies failures without exposing raw provider details or paths", async function () {
    const rpc = "https://rpc.example.test/secret-token";
    const payload = `0x${"ab".repeat(64)}`;
    const raw = `${rpc} ${payload}`;
    const cases = [
      [{ code: "CALL_EXCEPTION", revert: { name: "AccessControlUnauthorizedAccount" } }, "(CALL_EXCEPTION AccessControlUnauthorizedAccount)"],
      [{ code: "NONCE_EXPIRED" }, "(NONCE_EXPIRED)"],
      [{ code: "NETWORK_ERROR" }, "(NETWORK_ERROR)"],
      [{ code: "TIMEOUT" }, "(TIMEOUT)"],
      [{ code: "ENOENT", syscall: "open", path: "C:/Users/private/abi.json" }, "(ENOENT open)"],
      [{ code: "EPERM", syscall: "rename", path: "C:/Users/private/record.json" }, "(EPERM rename)"],
      [{ name: "TypeError" }, "(TypeError)"],
      [{ code: rpc, revert: { name: payload } }, null],
      [{ code: "ENOENT", syscall: rpc }, "(ENOENT)"],
      [{ name: raw }, null],
    ];
    for (const [fields, suffix] of cases) {
      const failure = Object.assign(new Error(raw), { shortMessage: raw, info: { url: rpc }, transaction: { data: payload }, data: payload }, fields);
      const injectedEthers = { ...ethers, provider: { getNetwork: async () => { throw failure; } } };
      let caught;
      try { await deployBadge({ ...options, ethers: injectedEthers }); } catch (error) { caught = error; }
      expect(caught).to.be.instanceOf(Error);
      expect(caught.message).to.include("Operation failed;");
      if (suffix) expect(caught.message.endsWith(suffix)).to.equal(true);
      else expect(caught.message.endsWith("succeeded.")).to.equal(true);
      expect(caught.message).not.to.match(/http|0x[0-9a-f]{64,}|C:\/Users|private/i);
      expect(caught.message).not.to.include(rpc);
    }
    expect(await readdir(outDir)).to.deep.equal([]);
  });

  it("archives the previous record on a new deployment", async function () {
    const first = await deployBadge(options);
    const second = await deployBadge(options);
    expect(first.address).not.to.equal(second.address);
    const history = await readdir(join(outDir, "history"));
    expect(history).to.have.length(1);
    expect(JSON.parse(await readFile(join(outDir, "history", history[0]), "utf8"))).to.deep.equal(first);
    expect(await read(outDir)).to.deep.equal(second);
  });

  it("rotates grant-first, revokes old issuance and supports explicit retries", async function () {
    const first = await deployBadge(options);
    const rotation = { ethers, networkName: "localhost", expectedChainId: 31337n, admin: deployer,
      newMinterAddress: replacement.address, outDir };
    const updated = await rotateMinter(rotation);
    expect(updated.minter).to.equal(replacement.address);
    for (const field of Object.keys(first).filter((key) => !["minter", "updatedAt"].includes(key))) expect(updated[field]).to.equal(first[field]);
    const badge = await ethers.getContractAt("HaweBadge", first.address);
    await expect(badge.connect(minter).mint(alice.address, "FIRST_SUBMISSION")).to.be.revertedWithCustomError(badge, "AccessControlUnauthorizedAccount");
    await badge.connect(replacement).mint(alice.address, "FIRST_SUBMISSION");
    const granted = await badge.queryFilter(badge.filters.RoleGranted(await badge.MINTER_ROLE(), replacement.address));
    const revoked = await badge.queryFilter(badge.filters.RoleRevoked(await badge.MINTER_ROLE(), minter.address));
    expect(granted[0].blockNumber).to.be.lessThan(revoked[0].blockNumber);
    expect(await readdir(join(outDir, "history"))).to.have.length(1);
    const nonce = await ethers.provider.getTransactionCount(deployer.address);
    await rotateMinter({ ...rotation, oldMinterAddress: minter.address });
    expect(await ethers.provider.getTransactionCount(deployer.address)).to.equal(nonce);
    await expect(rotateMinter({ ...rotation, admin: alice, oldMinterAddress: minter.address })).to.be.rejectedWith("not contract admin");
  });

  it("rejects invalid rotation and mismatched record targets before transactions", async function () {
    const first = await deployBadge(options);
    const rotation = { ethers, networkName: "localhost", expectedChainId: 31337n, admin: deployer, outDir };
    const nonce = await ethers.provider.getTransactionCount(deployer.address);
    for (const newMinterAddress of [ethers.ZeroAddress, "bad", deployer.address, minter.address]) {
      await expect(rotateMinter({ ...rotation, newMinterAddress })).to.be.rejected;
    }
    await expect(rotateMinter({ ...rotation, newMinterAddress: replacement.address, contractAddress: alice.address })).to.be.rejectedWith("differs from deployment record");
    expect(await ethers.provider.getTransactionCount(deployer.address)).to.equal(nonce);
    expect(await read(outDir)).to.deep.equal(first);
  });

  it("rotates without a record when explicit contract and old minter are supplied", async function () {
    const badge = await ethers.deployContract("HaweBadge", ["HAWE Badge", "HAWEB", BASE, deployer.address], deployer);
    await badge.grantRole(await badge.MINTER_ROLE(), minter.address);
    await rotateMinter({ ethers, networkName: "localhost", expectedChainId: 31337n, admin: deployer,
      contractAddress: await badge.getAddress(), oldMinterAddress: minter.address, newMinterAddress: replacement.address, outDir });
    expect(await badge.hasRole(await badge.MINTER_ROLE(), replacement.address)).to.equal(true);
    expect(await badge.hasRole(await badge.MINTER_ROLE(), minter.address)).to.equal(false);
    expect(await readdir(outDir)).to.deep.equal([]);
  });

  it("keeps the committed ABI byte-for-byte equal to the compiler artifact", async function () {
    expect(await readFile(join(chainRoot, "abi/HaweBadge.json"), "utf8")).to.equal(serializeAbi((await artifacts.readArtifact("HaweBadge")).abi));
  });

  it("validates Base Sepolia metadata and rejects unsupported networks offline", function () {
    for (const uri of [BASE, "https://localhost/", "https://127.0.0.1/", "https://[::1]/", "https://example.test/meta", "https://user:password@example.test/"]) {
      expect(() => validateBaseURI(uri, "baseSepolia")).to.throw();
    }
    expect(() => validateBaseURI("https://metadata.example.test/badges/meta/", "baseSepolia")).not.to.throw();
    for (const name of [undefined, "default", "hardhat", "mainnet", "toString"]) expect(() => networkSettings(name)).to.throw("Unsupported network");
  });
});
