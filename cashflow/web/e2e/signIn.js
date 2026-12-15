/** A new person signs in with a new number and sets up their business. */
export async function signInWithNewBusiness(page, name) {
  await page.goto('/');
  await page.getByLabel('Mobile number').fill(`9${Math.floor(100000000 + Math.random() * 900000000)}`);
  await page.getByRole('button', { name: 'Send code' }).click();
  const code = await page.getByTestId('dev-code').textContent();
  await page.getByLabel('6-digit code').fill(code);
  await page.getByRole('button', { name: 'Sign in' }).click();

  await page.getByLabel('Business name').fill(name);
  await page.getByLabel('Udyam registration number').fill('UDYAM-MH-01-0000001');
  await page.getByLabel('UPI ID that receives payments').fill('sharma@okbank');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('link', { name: 'Buyers', exact: true }).waitFor();
}
