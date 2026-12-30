// SPDX-License-Identifier: UNLICENSED
pragma solidity ^0.8.20;

contract Admin {
    // 對應 MySQL eth_admin 的欄位；資料庫約束不會由 struct 自動實作。
    struct Admin_Employee {
        int32 id;
        string account;
        string password;
        int32 level;
        string create_date; // DATE，以 YYYY-MM-DD 表示。
        string create_account;
        string mail;
        string phone;
        string address_; // 對應 address；address 為 Solidity 保留字。
        string hash_key;
    }

    // timestamp 為 UTC Unix 時間戳（秒），可轉換為完整日期與時間。
    event AdminApproveLog(
        uint256 timestamp,
        string admin_account,
        address indexed admin_address,
        string client_acount
    );

    function admin_approve(
        string calldata admin_account,
        address admin_address,
        string calldata client_acount
    ) external returns (bool) {
        emit AdminApproveLog(block.timestamp, admin_account, admin_address, client_acount);
        return true;
    }

    // Connectivity check for the contract_api integration; returns a fixed string.
    function test() external pure returns (string memory) {
        return "test";
    }
}
