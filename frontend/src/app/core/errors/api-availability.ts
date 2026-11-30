import { HttpErrorResponse } from '@angular/common/http';

export function isApiUnavailable(error: unknown): error is HttpErrorResponse {
  return error instanceof HttpErrorResponse && [0, 502, 503, 504].includes(error.status);
}
