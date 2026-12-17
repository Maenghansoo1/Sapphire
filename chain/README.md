# HA'WE badge contracts (TODO_3/B1)

Local ERC-721 Enumerable + ERC-5192 soulbound badges, with local and Base Sepolia deployment tooling (B2). No mainnet deployment path is provided.

## Toolchain and commands

Verified on Node **24.14.0**, npm **11.19.1**, Hardhat **3.23.0**, `@nomicfoundation/hardhat-toolbox-mocha-ethers` **4.0.0**, OpenZeppelin Contracts **5.7.0**, and Solidity **0.8.28** (default optimizer settings, Cancun EVM target). The lockfile also fixes ethers **6.17.0**, Mocha **12.0.3**, and Chai **6.3.0**. Hardhat 3 runs on the installed Node 24 without a Node compatibility warning.

From `chain/`, install with `npm ci`, compile with `npx hardhat compile`, and test with `npx hardhat test` (or `npm run compile` / `npm test`). The first compilation downloads the pinned Solidity compiler. Tests use only Hardhat's built-in local network and accounts; no external RPC or credentials are needed. Generated artifacts, cache and TypeChain output are ignored.

## Contract API

`HaweBadge(name, symbol, baseURI, admin)` grants only `DEFAULT_ADMIN_ROLE` to the supplied nonzero admin. A distinct deployer gets no role; nobody receives `MINTER_ROLE` automatically. The admin grants/revokes the issuing role using inherited AccessControl functions.

- `mint(address,string) returns (uint256)`: MINTER only. IDs start at 1 and increase; one live token per address/code. Codes contain 1–40 ASCII bytes from `A-Z`, `0-9`, `_`. Uses `_mint`, with no receiver callback, including for contract recipients.
- `burn(uint256)`: MINTER only; deletes issuance state and permits reissuance with a new ID.
- `locked(uint256)`, `badgeCodeOf(uint256)`, `issuedAtOf(uint256)`, `tokenURI(uint256)`: require an existing token. Lock state is always true; issuance time is the mint block timestamp.
- `has(address,string)`, `tokenIdOf(address,string)`: issuance lookup; missing values are false and 0.
- `tokensOfOwner(address)`: enumerates live token IDs with **O(owner balance)** cost. The server currently limits issuance to its 13-code catalog; the contract validates code format but does not enforce catalog membership or a 13-token cap. Clients should account for larger balances if the catalog expands.
- `baseURI()`, `setBaseURI(string)`: only the admin may change the base. URIs concatenate `baseURI + badgeCode + ".json"`; include the desired trailing slash in the base. Changes affect existing tokens.
- Standard ERC-721 metadata/enumeration, ERC-165 and AccessControl views remain available. Transfers and both approval methods revert with `Soulbound`.

Events: `BadgeIssued(address indexed to,uint256 indexed tokenId,string badgeCode,uint64 issuedAt)`, followed by ERC-5192 `Locked(uint256 tokenId)`; `BadgeBurned(uint256 indexed tokenId)`; `BaseURIChanged(string newBaseURI)`. Standard ERC-721 and AccessControl events are inherited. `Unlocked` is declared by the interface but never emitted.

Custom errors: `AlreadyIssued(address to,string badgeCode)`, `Soulbound()`, `InvalidBadgeCode()`, `ZeroAddress()`. Missing-token and role errors come from OpenZeppelin (`ERC721NonexistentToken`, `AccessControlUnauthorizedAccount`). ERC-5192 interface ID is `0xb45a3c0e`.

## Security and operations

Keep administration and issuance keys separate. Admin permission alone does not permit mint/burn, though an admin can grant roles. Never commit private keys, seeds or RPC credentials. No proxy or upgrade mechanism exists: a contract defect requires redeployment and reissuance; the detailed operations runbook belongs to D3. Burning removes live state but cannot erase historical events. Store only anonymous addresses, badge codes, timestamps and token IDs on-chain, never personal data or group/mission/submission IDs.

The 12 tests cover role separation/revocation, validation, duplicate issuance, events, callback-free minting, every transfer/approval overload, burns/reissuance, enumeration, interface support, metadata updates, and 200 reproducible random operations with ownership/supply assertions. A gas-reference test prints one mint and burn receipt; these figures are illustrative, not a gas budget or testnet fee estimate.

Installation currently reports 16 development-tool dependency audit findings (3 moderate, 13 high), rooted in Zod, glob and minimatch and propagated through Hardhat/Mocha plugins. No forced dependency upgrades were applied.

Toolbox configuration reference: [official Hardhat documentation](https://hardhat.org/docs/plugins/hardhat-toolbox-mocha-ethers).

## Deployment setup (B2)

Run `npm ci` and `npm run export-abi` from `chain/`. The committed `abi/HaweBadge.json` contains only the compiled ABI, serialized with two-space indentation and a final newline. Tests detect ABI drift. No new dependencies are needed. `.env.example` lists input names only; files are **not automatically loaded**. Use shell environment variables for script inputs. RPC URL, operations private key and optional Etherscan key can also be stored using `npx hardhat keystore set CHAIN_BASE_SEPOLIA_RPC_URL`, `npx hardhat keystore set CHAIN_DEPLOYER_PRIVATE_KEY`, and `npx hardhat keystore set CHAIN_ETHERSCAN_API_KEY` (interactive prompts; recommended for the private key). These Hardhat configuration variables are lazy: local compilation/tests do not need them.

For local deployment, start `npm run node` in a separate terminal. Hardhat account #0 is the operations signer; use account #1 as minter and account #2 as replacement (copy their public addresses from the node). These are **public local-only test keys: never use them for real funds**. Stop the node with Ctrl+C when finished.

PowerShell, in a second terminal:

```powershell
$env:CHAIN_MINTER_ADDRESS = '<account #1 address>'
$env:CHAIN_BASE_URI = 'http://localhost:8080/badges/meta/'
npm run deploy:local
$env:CHAIN_NEW_MINTER_ADDRESS = '<account #2 address>'
npm run rotate-minter:local
```

Bash equivalent:

```bash
export CHAIN_MINTER_ADDRESS='<account #1 address>'
export CHAIN_BASE_URI='http://localhost:8080/badges/meta/'
npm run deploy:local
export CHAIN_NEW_MINTER_ADDRESS='<account #2 address>'
npm run rotate-minter:local
```

For Base Sepolia, prepare a provider endpoint, a funded operations account (faucet), the **address only** of a separate server issuing account, and a publicly accessible HTTPS metadata base ending in `/badges/meta/`. Set RPC and operations key through the keystore prompts above. Set `CHAIN_MINTER_ADDRESS` and `CHAIN_BASE_URI` in your shell as in the examples, using the server issuing address and public HTTPS base, then run `npm run deploy:base-sepolia`. `CHAIN_TOKEN_NAME` and `CHAIN_TOKEN_SYMBOL` optionally override `HAWE Badge` / `HAWEB`. Localhost metadata and non-HTTPS URLs are rejected on Base Sepolia. No testnet deployment was performed during B2 implementation.

Only explicit `localhost` (31337) and `baseSepolia` (84532) networks are allowed. The provider chain ID is checked before transactions. Zero balance produces a faucet message. The deployment signer becomes admin, and must differ from the minter; the script verifies that admin has no mint role before writing the record.

## Records, resume and rotation

Local output is `deployments/local.json` (ignored). Base Sepolia output is `deployments/base-sepolia.json` (commit after deployment). Both contain exactly `network`, numeric `chainId`, checksummed `address`, `deployer`, `minter`, ISO `deployedAt`/`updatedAt`, numeric `blockNumber`, `txHash`, `baseURI`, `tokenName`, `tokenSymbol`, and `abiHash`. The hash is SHA-256 of the exact committed ABI file bytes, prefixed by `sha256:`. Records contain no private keys or RPC/API credentials. C1 consumes the ABI and deployment record's `address`/`chainId`.

A new deployment archives any previous record under `deployments/history/` before replacement, using a safe timestamp and unique suffix. Local history is ignored; Base Sepolia history is commit-worthy. Writes use a temporary file and rename. Run only one deployment/rotation operation per network at a time; these scripts do not implement cross-process locking.

If deployment succeeds but role assignment or record writing fails, use the printed public contract address as `CHAIN_EXISTING_ADDRESS` and rerun the same deployment command. This resumes without a new deployment and skips an existing role grant. It verifies code, admin and metadata first. Matching records retain `deployedAt`, `blockNumber`, `txHash`; without a matching record those fields are `null` rather than invented. Resuming the same address does not archive history; if the record belongs to a different address, it is archived before replacement. Clear `CHAIN_EXISTING_ADDRESS` before an intentional new deployment.

For rotation, set `CHAIN_NEW_MINTER_ADDRESS` and run `npm run rotate-minter:local` or `npm run rotate-minter:base-sepolia`. Contract address defaults to the record (override with `CHAIN_EXISTING_ADDRESS`); old minter defaults to its `minter` field (override with `CHAIN_OLD_MINTER_ADDRESS`). New must differ from old and the admin signer. Order is grant new → confirm new role → revoke old → confirm revocation → archive/update record. Only `minter` and `updatedAt` change in the record. An explicit target that differs from an existing record is rejected. With no record, provide both target and old minter; roles change but no record is invented.

For an idempotent retry **after the record already changed**, explicitly supply the original `CHAIN_OLD_MINTER_ADDRESS`; otherwise the record now identifies the new minter as old, and the same-address validation correctly stops. An interrupted grant/revoke can temporarily leave both minters authorized; rerun with the same explicit old/new addresses to finish. Roles already in the requested state require no new transactions.

Optional explorer verification (not run by deployment scripts):

```text
npx hardhat verify --build-profile default --network baseSepolia <address> "HAWE Badge" "HAWEB" <baseURI> <admin>
```

Use the actual recorded constructor arguments and set `CHAIN_ETHERSCAN_API_KEY` through keystore or environment, never Git. Explicit `--build-profile default` matches the deployment build; the verify plugin otherwise defaults to production. See the installed plugin README and [Hardhat verification guide](https://hardhat.org/docs/plugins/hardhat-verify). The script prints the Base Sepolia address explorer link after success. A testnet reset requires redeployment and reissuance; the detailed recovery runbook belongs to D3.
