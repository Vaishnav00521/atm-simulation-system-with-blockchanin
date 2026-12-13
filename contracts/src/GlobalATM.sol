// SPDX-License-Identifier: MIT
pragma solidity 0.8.28;

/**
 * The bank's treasury. Who owns what is recorded in the application's ledger; this
 * contract only holds the bank's ether and pays out withdrawals that the ledger has
 * already debited.
 *
 * Each payment carries a reference and is paid at most once, so a payment that is
 * sent again (after a crash, a lost response or a replaced transaction) cannot pay twice.
 */
contract GlobalATM {
    /// The account that may move the treasury and appoint the operator. Keep its key offline.
    address public owner;
    /// The account the server signs payouts with.
    address public operator;
    /// Set by the owner to stop payouts, for example when the operator key is lost.
    bool public paused;
    /// References that have been paid.
    mapping(bytes32 => bool) public paid;

    bool private entered;

    event Deposit(address indexed from, uint256 amount);
    event Payout(bytes32 indexed reference_, address indexed to, uint256 amount);
    event Withdrawal(address indexed to, uint256 amount);
    event OperatorChanged(address indexed operator);
    event OwnershipTransferred(address indexed from, address indexed to);
    event PausedChanged(bool paused);

    error NotOwner();
    error NotOperator();
    error Paused();
    error AlreadyPaid(bytes32 reference_);
    error ZeroAmount();
    error ZeroAddress();
    error InsufficientFunds(uint256 requested, uint256 available);
    error TransferFailed();
    error Reentrancy();

    modifier onlyOwner() {
        if (msg.sender != owner) revert NotOwner();
        _;
    }

    modifier nonReentrant() {
        if (entered) revert Reentrancy();
        entered = true;
        _;
        entered = false;
    }

    constructor() {
        owner = msg.sender;
        operator = msg.sender;
    }

    /// Adds to the treasury.
    function deposit() external payable {
        if (msg.value == 0) revert ZeroAmount();
        emit Deposit(msg.sender, msg.value);
    }

    receive() external payable {
        emit Deposit(msg.sender, msg.value);
    }

    /// Pays a withdrawal to a customer's wallet.
    function payOut(bytes32 reference_, address payable to, uint256 amount) external nonReentrant {
        if (msg.sender != operator) revert NotOperator();
        if (paused) revert Paused();
        if (paid[reference_]) revert AlreadyPaid(reference_);
        if (to == address(0)) revert ZeroAddress();
        paid[reference_] = true;
        emit Payout(reference_, to, amount);
        _send(to, amount);
    }

    /// Returns treasury funds to the owner.
    function withdraw(uint256 amount) external onlyOwner nonReentrant {
        emit Withdrawal(owner, amount);
        _send(payable(owner), amount);
    }

    function setOperator(address newOperator) external onlyOwner {
        if (newOperator == address(0)) revert ZeroAddress();
        operator = newOperator;
        emit OperatorChanged(newOperator);
    }

    function setPaused(bool value) external onlyOwner {
        paused = value;
        emit PausedChanged(value);
    }

    function transferOwnership(address newOwner) external onlyOwner {
        if (newOwner == address(0)) revert ZeroAddress();
        emit OwnershipTransferred(owner, newOwner);
        owner = newOwner;
    }

    function _send(address payable to, uint256 amount) private {
        if (amount == 0) revert ZeroAmount();
        if (amount > address(this).balance) revert InsufficientFunds(amount, address(this).balance);
        (bool success, ) = to.call{value: amount}("");
        if (!success) revert TransferFailed();
    }
}
