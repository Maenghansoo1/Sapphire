import { readFile, writeFile, mkdir, copyFile, rename } from "node:fs/promises";
import { join, dirname } from "node:path";
import { fileURLToPath } from "node:url";
import { createHash, randomUUID } from "node:crypto";

export const chainRoot = fileURLToPath(new URL("../../", import.meta.url));
export const networks = Object.freeze({
  localhost: { chainId: 31337n, file: "local.json" },
  baseSepolia: { chainId: 84532n, file: "base-sepolia.json" },
});
class InputError extends Error {}
const requireThat = (condition, message) => { if (!condition) throw new InputError(message); };
export function networkSettings(name) {
  requireThat(Object.hasOwn(networks, name), "Unsupported network; select localhost or baseSepolia explicitly.");
  return networks[name];
}
export const serializeAbi = (abi) => JSON.stringify(abi, null, 2) + "\n";
export const abiHash = (bytes) => `sha256:${createHash("sha256").update(bytes).digest("hex")}`;
export async function exportAbi() {
  const artifact = JSON.parse(await readFile(join(chainRoot, "artifacts/contracts/HaweBadge.sol/HaweBadge.json"), "utf8"));
  const bytes = serializeAbi(artifact.abi);
  await mkdir(join(chainRoot, "abi"), { recursive: true });
  await writeFile(join(chainRoot, "abi/HaweBadge.json"), bytes);
  return abiHash(bytes);
}
export function validateBaseURI(baseURI, networkName) {
  let url;
  try { url = new URL(baseURI); } catch { throw new InputError("CHAIN_BASE_URI must be an HTTP(S) URL ending in /."); }
  requireThat(typeof baseURI === "string" && /^https?:\/\//.test(baseURI) && baseURI.endsWith("/") &&
    !url.username && !url.password && !url.search && !url.hash, "CHAIN_BASE_URI must be an HTTP(S) URL ending in /, without credentials, query or fragment.");
  if (networkName === "baseSepolia") {
    requireThat(url.protocol === "https:" && !["localhost", "127.0.0.1", "[::1]"].includes(url.hostname),
      "Base Sepolia metadata requires public HTTPS, not localhost.");
  }
}
function address(ethers, value, label) {
  requireThat(typeof value === "string" && ethers.isAddress(value) && value.toLowerCase() !== ethers.ZeroAddress,
    `${label} must be a valid nonzero address.`);
  return ethers.getAddress(value);
}
async function readRecord(path) {
  try { return JSON.parse(await readFile(path, "utf8")); }
  catch (error) { if (error.code === "ENOENT") return null; throw error; }
}
async function archive(path, file) {
  const history = join(dirname(path), "history");
  await mkdir(history, { recursive: true });
  await copyFile(path, join(history, `${file.slice(0, -5)}-${new Date().toISOString().replaceAll(":", "-")}-${randomUUID()}.json`));
  console.warn("Previous deployment record archived in history.");
}
async function save(path, record) {
  await mkdir(dirname(path), { recursive: true });
  const temporary = `${path}.${randomUUID()}.tmp`;
  await writeFile(temporary, JSON.stringify(record, null, 2) + "\n");
  await rename(temporary, path);
}
async function checkChain(ethers, expectedChainId) {
  const actual = (await ethers.provider.getNetwork()).chainId;
  requireThat(actual === BigInt(expectedChainId), `RPC chain ID ${actual} differs from expected ${expectedChainId}.`);
}
async function guarded(action) {
  try { return await action(); }
  catch (error) {
    if (error instanceof InputError) throw error;
    // Provider errors can contain credentials, RPC URLs or signed transactions.
    if (error?.code === "INSUFFICIENT_FUNDS" || error?.info?.error?.code === "INSUFFICIENT_FUNDS") {
      throw new InputError("Insufficient funds; fund the operations account using a faucet.");
    }
    const safeLabel = (value) => typeof value === "string" && /^[A-Za-z0-9_]+$/.test(value) && !/^0x[0-9a-f]{64,}$/i.test(value);
    const labels = (error?.syscall ? [error?.code, error.syscall] :
      error?.code ? [error.code, error.revert?.name] : [error?.name]).filter(safeLabel);
    const classification = labels.length ? ` (${labels.join(" ")})` : "";
    // Omit paths entirely: even relative provider-supplied paths may contain secrets.
    throw new InputError("Operation failed; check RPC availability, signer funds, contract state and output permissions. Resume using the deployed address if a transaction already succeeded." + classification);
  }
}
function summary(record, path) {
  console.log(`Contract ${record.address}; chain ID ${record.chainId}; record ${path}`);
  if (record.network === "baseSepolia") console.log(`https://sepolia.basescan.org/address/${record.address}`);
}

export async function deployBadge({ ethers, networkName, expectedChainId, deployer, minterAddress, baseURI,
  tokenName = "HAWE Badge", tokenSymbol = "HAWEB", outDir, existingAddress, now = () => new Date() }) {
  return guarded(async () => {
    const { file } = networkSettings(networkName);
    const admin = address(ethers, await deployer.getAddress(), "Deployer");
    const minter = address(ethers, minterAddress, "CHAIN_MINTER_ADDRESS");
    requireThat(minter !== admin, "Minter must differ from deployer/admin.");
    validateBaseURI(baseURI, networkName);
    requireThat(typeof tokenName === "string" && tokenName.trim() && typeof tokenSymbol === "string" && tokenSymbol.trim(), "Token name and symbol must not be empty.");
    if (existingAddress) existingAddress = address(ethers, existingAddress, "CHAIN_EXISTING_ADDRESS");
    await checkChain(ethers, expectedChainId);
    requireThat(await ethers.provider.getBalance(admin) > 0n, "Operations account has zero balance; faucet funding required.");
    const path = join(outDir, file);
    const previous = await readRecord(path);
    const abiBytes = await readFile(join(chainRoot, "abi/HaweBadge.json"));
    const artifact = JSON.parse(await readFile(join(chainRoot, "artifacts/contracts/HaweBadge.sol/HaweBadge.json"), "utf8"));
    requireThat(serializeAbi(artifact.abi) === abiBytes.toString(), "ABI drift; run npm run export-abi before deployment.");
    let badge;
    let provenance = { deployedAt: null, blockNumber: null, txHash: null };
    if (existingAddress) {
      requireThat(await ethers.provider.getCode(existingAddress) !== "0x", "Existing contract address has no code.");
      badge = await ethers.getContractAt("HaweBadge", existingAddress, deployer);
      if (previous?.address?.toLowerCase() === existingAddress.toLowerCase()) {
        provenance = { deployedAt: previous.deployedAt, blockNumber: previous.blockNumber, txHash: previous.txHash };
      }
    } else {
      if (previous) await archive(path, file);
      badge = await ethers.deployContract("HaweBadge", [tokenName, tokenSymbol, baseURI, admin], deployer);
      await badge.waitForDeployment();
      // Publish only the public address so a later grant/write failure can be resumed.
      console.log(`Deployed contract: ${await badge.getAddress()}`);
      const receipt = await badge.deploymentTransaction().wait();
      provenance = { deployedAt: now().toISOString(), blockNumber: receipt.blockNumber, txHash: receipt.hash };
    }
    const role = await badge.MINTER_ROLE();
    requireThat(await badge.hasRole(await badge.DEFAULT_ADMIN_ROLE(), admin), "Signer is not contract admin.");
    requireThat(!await badge.hasRole(role, admin), "Admin must not have MINTER_ROLE.");
    requireThat(await badge.baseURI() === baseURI && await badge.name() === tokenName && await badge.symbol() === tokenSymbol,
      "Contract metadata does not match deployment inputs.");
    requireThat(await badge.supportsInterface("0xb45a3c0e"), "Contract does not support ERC-5192.");
    if (!await badge.hasRole(role, minter)) await (await badge.grantRole(role, minter)).wait();
    requireThat(await badge.hasRole(role, minter) && !await badge.hasRole(role, admin) &&
      await badge.hasRole(await badge.DEFAULT_ADMIN_ROLE(), admin), "Role verification failed.");
    const record = { network: networkName, chainId: Number(expectedChainId), address: ethers.getAddress(await badge.getAddress()),
      deployer: admin, minter, ...provenance, baseURI, tokenName, tokenSymbol, abiHash: abiHash(abiBytes), updatedAt: now().toISOString() };
    if (existingAddress && previous && previous.address?.toLowerCase() !== existingAddress.toLowerCase()) {
      await archive(path, file);
    }
    await save(path, record);
    summary(record, path);
    return record;
  });
}

export async function rotateMinter({ ethers, networkName, expectedChainId, admin, contractAddress,
  oldMinterAddress, newMinterAddress, outDir }) {
  return guarded(async () => {
    const { file } = networkSettings(networkName);
    const path = join(outDir, file);
    const previous = await readRecord(path);
    const target = address(ethers, contractAddress ?? previous?.address, "Contract address");
    // Never update a different deployment's record or use its minter implicitly.
    requireThat(!previous || previous.address?.toLowerCase() === target.toLowerCase(), "Contract address differs from deployment record.");
    const signer = address(ethers, await admin.getAddress(), "Admin");
    const oldMinter = address(ethers, oldMinterAddress ?? previous?.minter, "Old minter");
    const newMinter = address(ethers, newMinterAddress, "CHAIN_NEW_MINTER_ADDRESS");
    requireThat(newMinter !== oldMinter && newMinter !== signer, "New minter must differ from old minter and admin; use explicit CHAIN_OLD_MINTER_ADDRESS when retrying.");
    await checkChain(ethers, expectedChainId);
    requireThat(await ethers.provider.getCode(target) !== "0x", "Contract address has no code.");
    const badge = await ethers.getContractAt("HaweBadge", target, admin);
    requireThat(await badge.hasRole(await badge.DEFAULT_ADMIN_ROLE(), signer), "Signer is not contract admin.");
    const role = await badge.MINTER_ROLE();
    if (!await badge.hasRole(role, newMinter)) await (await badge.grantRole(role, newMinter)).wait();
    requireThat(await badge.hasRole(role, newMinter), "New minter role verification failed.");
    if (await badge.hasRole(role, oldMinter)) await (await badge.revokeRole(role, oldMinter)).wait();
    requireThat(!await badge.hasRole(role, oldMinter), "Old minter role revocation failed.");
    const record = previous ? { ...previous, minter: newMinter, updatedAt: new Date().toISOString() } :
      { network: networkName, chainId: Number(expectedChainId), address: target, minter: newMinter };
    if (previous) { await archive(path, file); await save(path, record); }
    else console.warn("No deployment record found; roles updated without writing a record.");
    summary(record, previous ? path : "not written");
    return record;
  });
}
