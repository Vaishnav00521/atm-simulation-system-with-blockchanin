// SPDX-License-Identifier: MIT
pragma solidity 0.8.28;

import {GlobalATM} from "../src/GlobalATM.sol";

/// The parts of Foundry's cheatcodes used here, so that no library has to be downloaded.
interface Vm {
    function deal(address account, uint256 balance) external;
    function prank(address sender) external;
    function expectRevert(bytes calldata revertData) external;
    function expectRevert(bytes4 selector) external;
    function expectEmit(bool topic1, bool topic2, bool topic3, bool data) external;
}

/// Tries to take a second payment while receiving the first.
contract Greedy {
    GlobalATM public immutable atm;
    bytes public lastError;

    constructor(GlobalATM atm_) {
        atm = atm_;
    }

    receive() external payable {
        try atm.payOut(keccak256("again"), payable(address(this)), msg.value) {}
        catch (bytes memory reason) {
            lastError = reason;
        }
    }
}

contract Refusing {
    receive() external payable {
        revert("no");
    }
}

contract GlobalATMTest {
    Vm private constant vm = Vm(0x7109709ECfa91a80626fF3989D68f67F5b1DD12D);

    event Deposit(address indexed from, uint256 amount);
    event Payout(bytes32 indexed reference_, address indexed to, uint256 amount);

    GlobalATM private atm;
    address payable private constant CUSTOMER = payable(address(0xC0FFEE));
    address private constant SERVER = address(0x5E);
    address private constant STRANGER = address(0xBAD);

    function setUp() public {
        atm = new GlobalATM();
        vm.deal(address(this), 100 ether);
        atm.deposit{value: 10 ether}();
        atm.setOperator(SERVER);
    }

    receive() external payable {}

    function testDeployerOwnsTheTreasury() public view {
        require(atm.owner() == address(this), "owner");
        require(address(atm).balance == 10 ether, "balance");
    }

    function testDepositsAreRecorded() public {
        vm.expectEmit(true, false, false, true);
        emit Deposit(address(this), 1 ether);
        atm.deposit{value: 1 ether}();

        vm.expectEmit(true, false, false, true);
        emit Deposit(address(this), 2 ether);
        (bool sent, ) = address(atm).call{value: 2 ether}("");

        require(sent && address(atm).balance == 13 ether, "balance");
    }

    function testEmptyDepositIsRefused() public {
        vm.expectRevert(GlobalATM.ZeroAmount.selector);
        atm.deposit();
    }

    function testOperatorPaysACustomerOnce() public {
        bytes32 ref = keccak256("payment-1");

        vm.expectEmit(true, true, false, true);
        emit Payout(ref, CUSTOMER, 1 ether);
        vm.prank(SERVER);
        atm.payOut(ref, CUSTOMER, 1 ether);

        require(CUSTOMER.balance == 1 ether, "paid");
        require(atm.paid(ref), "recorded");

        vm.expectRevert(abi.encodeWithSelector(GlobalATM.AlreadyPaid.selector, ref));
        vm.prank(SERVER);
        atm.payOut(ref, CUSTOMER, 1 ether);
        require(CUSTOMER.balance == 1 ether, "paid twice");
    }

    function testOnlyTheOperatorPaysOut() public {
        vm.expectRevert(GlobalATM.NotOperator.selector);
        vm.prank(STRANGER);
        atm.payOut(keccak256("x"), CUSTOMER, 1 ether);

        // Not even the owner, whose key is kept apart
        vm.expectRevert(GlobalATM.NotOperator.selector);
        atm.payOut(keccak256("x"), CUSTOMER, 1 ether);
    }

    function testCannotPayMoreThanTheTreasuryHolds() public {
        vm.expectRevert(abi.encodeWithSelector(GlobalATM.InsufficientFunds.selector, 11 ether, 10 ether));
        vm.prank(SERVER);
        atm.payOut(keccak256("big"), CUSTOMER, 11 ether);
        // A refused payment can be tried again later
        require(!atm.paid(keccak256("big")), "marked paid");
    }

    function testZeroAmountAndZeroAddressAreRefused() public {
        vm.expectRevert(GlobalATM.ZeroAmount.selector);
        vm.prank(SERVER);
        atm.payOut(keccak256("zero"), CUSTOMER, 0);

        vm.expectRevert(GlobalATM.ZeroAddress.selector);
        vm.prank(SERVER);
        atm.payOut(keccak256("nowhere"), payable(address(0)), 1 ether);
    }

    function testReentrantPayoutIsBlocked() public {
        Greedy greedy = new Greedy(atm);
        atm.setOperator(address(greedy));

        vm.prank(address(greedy));
        atm.payOut(keccak256("first"), payable(address(greedy)), 1 ether);

        require(address(greedy).balance == 1 ether, "took more");
        require(bytes4(greedy.lastError()) == GlobalATM.Reentrancy.selector, "wrong reason");
    }

    function testARecipientThatRefusesLeavesThePaymentUnpaid() public {
        Refusing refusing = new Refusing();

        vm.expectRevert(GlobalATM.TransferFailed.selector);
        vm.prank(SERVER);
        atm.payOut(keccak256("refused"), payable(address(refusing)), 1 ether);

        require(!atm.paid(keccak256("refused")), "marked paid");
    }

    function testPausingStopsPayouts() public {
        atm.setPaused(true);
        vm.expectRevert(GlobalATM.Paused.selector);
        vm.prank(SERVER);
        atm.payOut(keccak256("p"), CUSTOMER, 1 ether);

        atm.setPaused(false);
        vm.prank(SERVER);
        atm.payOut(keccak256("p"), CUSTOMER, 1 ether);
        require(CUSTOMER.balance == 1 ether, "paid");
    }

    function testOnlyTheOwnerManagesTheContract() public {
        vm.expectRevert(GlobalATM.NotOwner.selector);
        vm.prank(SERVER);
        atm.withdraw(1 ether);

        vm.expectRevert(GlobalATM.NotOwner.selector);
        vm.prank(STRANGER);
        atm.setOperator(STRANGER);

        vm.expectRevert(GlobalATM.NotOwner.selector);
        vm.prank(STRANGER);
        atm.setPaused(true);

        vm.expectRevert(GlobalATM.NotOwner.selector);
        vm.prank(STRANGER);
        atm.transferOwnership(STRANGER);
    }

    function testOwnerTakesBackExactlyTheAmountAsked() public {
        uint256 before = address(this).balance;

        atm.withdraw(3 ether);

        require(address(this).balance == before + 3 ether, "received");
        require(address(atm).balance == 7 ether, "left");
    }

    function testOwnershipCanBeHandedOver() public {
        atm.transferOwnership(STRANGER);
        require(atm.owner() == STRANGER, "owner");
        vm.expectRevert(GlobalATM.NotOwner.selector);
        atm.withdraw(1 ether);
    }

    function testFuzzEveryReferenceIsPaidAtMostOnce(bytes32 ref, uint96 amount) public {
        uint256 value = 1 + (amount % 5 ether);
        vm.prank(SERVER);
        atm.payOut(ref, CUSTOMER, value);

        vm.expectRevert(abi.encodeWithSelector(GlobalATM.AlreadyPaid.selector, ref));
        vm.prank(SERVER);
        atm.payOut(ref, CUSTOMER, value);
        require(CUSTOMER.balance == value, "paid twice");
    }
}
