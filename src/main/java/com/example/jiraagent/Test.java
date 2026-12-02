package com.example.jiraagent;

import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class Test {
	
	/**
	 * I’d implement my own Merge Sort in descending order, because it gives a reliable O(n log n) time complexity and doesn’t depend on any inbuilt sorting method.
The only change is in the merge step: I compare elements so the larger value comes first, which naturally gives descending order.
For space, merge sort uses an auxiliary array, so the complexity is O(n).
If you want, I can write the full Java class now.
	 * @param strings
	 */
	public static void main(String... strings ) {
		//O(nlogn)
		//O(n)
		// Integer array
		// sort the array in descending order
		//dont use the library methods
		//
		int[] array = {2,3,13,33,12,14};
		Integer[] arr = {2,3,13,33,12,14};
		int arrLen = array.length;
	
		mergeSort(array, 0, arrLen-1);
		
		System.out.println(Arrays.toString(array));
		
		
		//Using library methods
		List<Integer> listArray = Arrays.asList(arr);
		
		Collections.sort(listArray, Comparator.reverseOrder() );
		System.out.println(listArray.toString());
		
	}
	
	private static void mergeSort
	(int[] array, int left, int right) {
		if(left>=right) return;
		int mid = left +( right-left)/2;
		mergeSort(array,left,mid);
		mergeSort(array,mid+1,right);
		merge(array, left, mid, right);

	}

	private static void merge(int[] arr, int left, int mid, int right) {
		
		int[] temp = new int[right-left+1];
		int i = left, j=mid+1, k=0;
		while(i<=mid && j <=right) {
			if(arr[i]>= arr[j]) {
				temp[k++] = arr[i++];
			}else {
				temp[k++] = arr[j++];
			}
		}
		while(i<=mid) temp[k++] = arr[i++];
		while(j<=right) temp[k++] = arr[j++];
		for(int x=0; x<temp.length; x++) {
			arr[left+x] = temp[x];
		}
	}
	
	
	

}
