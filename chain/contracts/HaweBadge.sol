// SPDX-License-Identifier: MIT
pragma solidity ^0.8.28;

import {ERC721} from "@openzeppelin/contracts/token/ERC721/ERC721.sol";
import {IERC721} from "@openzeppelin/contracts/token/ERC721/IERC721.sol";
import {ERC721Enumerable} from "@openzeppelin/contracts/token/ERC721/extensions/ERC721Enumerable.sol";
import {AccessControl} from "@openzeppelin/contracts/access/AccessControl.sol";
import {IERC5192} from "./interfaces/IERC5192.sol";

/// @notice Non-upgradeable badges; only the issuing role may mint or burn.
contract HaweBadge is ERC721Enumerable, AccessControl, IERC5192 {
    bytes32 public constant MINTER_ROLE = keccak256("MINTER_ROLE");
    uint256 private _nextTokenId = 1;
    string private _baseTokenURI;
    mapping(uint256 => string) private _badgeCodeOf;
    mapping(uint256 => uint64) private _issuedAtOf;
    mapping(bytes32 => uint256) private _issuedTokenOf;

    error AlreadyIssued(address to, string badgeCode);
    error Soulbound();
    error InvalidBadgeCode();
    error ZeroAddress();

    event BadgeIssued(address indexed to, uint256 indexed tokenId, string badgeCode, uint64 issuedAt);
    event BadgeBurned(uint256 indexed tokenId);
    event BaseURIChanged(string newBaseURI);

    constructor(string memory name_, string memory symbol_, string memory baseURI_, address admin)
        ERC721(name_, symbol_)
    {
        if (admin == address(0)) revert ZeroAddress();
        _baseTokenURI = baseURI_;
        _grantRole(DEFAULT_ADMIN_ROLE, admin);
    }

    /// @notice Issues once per address/code, without invoking a receiver callback.
    function mint(address to, string calldata badgeCode) external onlyRole(MINTER_ROLE) returns (uint256 tokenId) {
        if (to == address(0)) revert ZeroAddress();
        _validateCode(badgeCode);
        bytes32 key = keccak256(abi.encodePacked(to, badgeCode));
        if (_issuedTokenOf[key] != 0) revert AlreadyIssued(to, badgeCode);
        tokenId = _nextTokenId++;
        _mint(to, tokenId);
        uint64 issuedAt = uint64(block.timestamp);
        _badgeCodeOf[tokenId] = badgeCode;
        _issuedAtOf[tokenId] = issuedAt;
        _issuedTokenOf[key] = tokenId;
        emit BadgeIssued(to, tokenId, badgeCode, issuedAt);
        emit Locked(tokenId);
    }

    /// @notice Clears issuance state so the same address/code can be reissued.
    function burn(uint256 tokenId) external onlyRole(MINTER_ROLE) {
        address owner = _requireOwned(tokenId);
        delete _issuedTokenOf[keccak256(abi.encodePacked(owner, _badgeCodeOf[tokenId]))];
        delete _badgeCodeOf[tokenId];
        delete _issuedAtOf[tokenId];
        _burn(tokenId);
        emit BadgeBurned(tokenId);
    }

    function approve(address, uint256) public pure override(ERC721, IERC721) {
        revert Soulbound();
    }

    function setApprovalForAll(address, bool) public pure override(ERC721, IERC721) {
        revert Soulbound();
    }

    function _update(address to, uint256 tokenId, address auth) internal override returns (address) {
        address from = _ownerOf(tokenId);
        if (from != address(0) && to != address(0)) revert Soulbound();
        return super._update(to, tokenId, auth);
    }

    function _increaseBalance(address account, uint128 value) internal override {
        super._increaseBalance(account, value);
    }

    function locked(uint256 tokenId) external view returns (bool) {
        _requireOwned(tokenId);
        return true;
    }

    function badgeCodeOf(uint256 tokenId) external view returns (string memory) {
        _requireOwned(tokenId);
        return _badgeCodeOf[tokenId];
    }

    function issuedAtOf(uint256 tokenId) external view returns (uint64) {
        _requireOwned(tokenId);
        return _issuedAtOf[tokenId];
    }

    function has(address owner, string calldata badgeCode) external view returns (bool) {
        return _issuedTokenOf[keccak256(abi.encodePacked(owner, badgeCode))] != 0;
    }

    function tokenIdOf(address owner, string calldata badgeCode) external view returns (uint256) {
        return _issuedTokenOf[keccak256(abi.encodePacked(owner, badgeCode))];
    }

    /// @notice Cost grows linearly with this owner's badge count; catalog limits are enforced by the server.
    function tokensOfOwner(address owner) external view returns (uint256[] memory tokens) {
        uint256 count = balanceOf(owner);
        tokens = new uint256[](count);
        for (uint256 i = 0; i < count; i++) tokens[i] = tokenOfOwnerByIndex(owner, i);
    }

    function tokenURI(uint256 tokenId) public view override returns (string memory) {
        _requireOwned(tokenId);
        return string.concat(_baseTokenURI, _badgeCodeOf[tokenId], ".json");
    }

    function baseURI() external view returns (string memory) {
        return _baseTokenURI;
    }

    function setBaseURI(string calldata newBaseURI) external onlyRole(DEFAULT_ADMIN_ROLE) {
        _baseTokenURI = newBaseURI;
        emit BaseURIChanged(newBaseURI);
    }

    function supportsInterface(bytes4 interfaceId) public view override(ERC721Enumerable, AccessControl) returns (bool) {
        return interfaceId == type(IERC5192).interfaceId || super.supportsInterface(interfaceId);
    }

    function _validateCode(string calldata badgeCode) private pure {
        bytes memory code = bytes(badgeCode);
        if (code.length == 0 || code.length > 40) revert InvalidBadgeCode();
        for (uint256 i = 0; i < code.length; i++) {
            bytes1 c = code[i];
            if (!((c >= 0x41 && c <= 0x5a) || (c >= 0x30 && c <= 0x39) || c == 0x5f)) {
                revert InvalidBadgeCode();
            }
        }
    }
}
