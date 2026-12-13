/** What to tell the user when a request fails. */
export const errorMessage = (error, fallback = 'Something went wrong. Please try again.') =>
  error?.response?.data?.message
  || (error?.request && !error.response ? 'The server could not be reached.' : fallback);
