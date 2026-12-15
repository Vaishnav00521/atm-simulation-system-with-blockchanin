-- Being added to a business is an invitation until the person accepts it.
-- People already in a business stay in it.
alter table memberships add column accepted boolean not null default true;
