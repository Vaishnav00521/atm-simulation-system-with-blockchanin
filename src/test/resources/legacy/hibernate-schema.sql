-- The schema Hibernate (ddl-auto=update) created before Flyway was introduced.
    create table audit_events (
        id bigint not null auto_increment,
        timestamp datetime(6) not null,
        action varchar(255) not null,
        detail varchar(255),
        ip_address varchar(255) not null,
        outcome varchar(255) not null,
        username varchar(255) not null,
        primary key (id)
    ) engine=InnoDB;
    create table beneficiaries (
        currency_type varchar(3),
        id bigint not null auto_increment,
        user_id bigint not null,
        account_number varchar(255) not null,
        name varchar(255) not null,
        primary key (id)
    ) engine=InnoDB;
    create table scheduled_transactions (
        active bit,
        amount decimal(19,4),
        id bigint not null auto_increment,
        next_execution_time datetime(6),
        user_id bigint not null,
        cron_expression varchar(255),
        currency varchar(255),
        target_address varchar(255),
        type varchar(255),
        primary key (id)
    ) engine=InnoDB;
    create table support_tickets (
        created_at datetime(6),
        id bigint not null auto_increment,
        user_id bigint,
        description varchar(1000),
        status varchar(255),
        subject varchar(255) not null,
        primary key (id)
    ) engine=InnoDB;
    create table transactions (
        amount decimal(19,4),
        fee decimal(19,4),
        id bigint not null auto_increment,
        timestamp datetime(6),
        user_id bigint,
        currency varchar(255),
        reference_id varchar(255),
        status varchar(255),
        tx_hash varchar(255),
        type varchar(255),
        primary key (id)
    ) engine=InnoDB;
    create table users (
        balance decimal(38,2),
        crypto_balance float(53),
        fiat_balance float(53),
        kyc_verified bit,
        totp_enabled bit,
        id bigint not null auto_increment,
        webauthn_sign_count bigint,
        account_number varchar(500),
        totp_secret varchar(500),
        wallet_address varchar(500),
        anti_phishing_phrase varchar(255),
        password varchar(255) not null,
        role varchar(255),
        username varchar(255) not null,
        webauthn_credential_id tinyblob,
        webauthn_public_key tinyblob,
        primary key (id)
    ) engine=InnoDB;
    alter table transactions 
       add constraint UK4xfdpj81y81qfrgt8ponjp4b unique (reference_id);
    alter table users 
       add constraint UKr43af9ap4edm43mmtq01oddj6 unique (username);
    alter table beneficiaries 
       add constraint FKk8iehn8e7itlnc8pev97p1bty 
       foreign key (user_id) 
       references users (id);
    alter table scheduled_transactions 
       add constraint FK7eoo6e5xu2sfxwx17rrts9d91 
       foreign key (user_id) 
       references users (id);
    alter table support_tickets 
       add constraint FK4reg1h2465c00bg6dmqlv7ujv 
       foreign key (user_id) 
       references users (id);
    alter table transactions 
       add constraint FKqwv7rmvc8va8rep7piikrojds 
       foreign key (user_id) 
       references users (id);
